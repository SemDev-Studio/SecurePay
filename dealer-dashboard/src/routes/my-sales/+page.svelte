<script lang="ts">
  import { onMount } from 'svelte';
  import { apiClient } from '$lib/api/client';
  import Card from '$lib/components/ui/Card.svelte';
  import Badge from '$lib/components/ui/Badge.svelte';
  import KpiCard from '$lib/components/ui/KpiCard.svelte';
  import PageHeader from '$lib/components/ui/PageHeader.svelte';
  import TopBar from '$lib/components/layout/TopBar.svelte';

  interface Sale {
    id: string;
    customerName: string;
    imei: string;
    deviceModel: string;
    planName: string;
    totalLoanAmount: number;
    amountPaid: number;
    remainingBalance: number;
    dailyRate: number;
    nextPaymentDueEpochMillis: number;
    status: string;
    downPayment: number;
    createdAt: number;
  }

  interface SalesData {
    sales: Sale[];
    summary: {
      totalSales: number;
      totalDownPayments: number;
      activeLoans: number;
      totalRevenue: number;
    };
  }

  let data: SalesData | null = null;
  let loading = true;
  let error = '';

  onMount(async () => {
    await fetchSales();
  });

  async function fetchSales() {
    loading = true;
    error = '';
    try {
      const res = await apiClient('/api/my-sales');
      if (!res.ok) throw new Error('Failed to fetch sales');
      data = await res.json();
    } catch (e) {
      error = e instanceof Error ? e.message : 'Unknown error';
    } finally {
      loading = false;
    }
  }

  function formatCurrency(amount: number): string {
    return `GH₵${(amount / 100).toFixed(2)}`;
  }

  function formatDate(timestamp: number): string {
    const ms = timestamp < 1e11 ? timestamp * 1000 : timestamp;
    return new Date(ms).toLocaleDateString('en-US', {
      year: 'numeric',
      month: 'short',
      day: 'numeric'
    });
  }

  function statusVariant(status: string): 'active' | 'warning' | 'locked' | 'default' {
    switch (status) {
      case 'ACTIVE': return 'active';
      case 'WARNING': return 'warning';
      case 'LOCKED': return 'locked';
      default: return 'default';
    }
  }
</script>

<div class="page">
  <TopBar showSearch={false} />

  <PageHeader title="My Sales" subtitle="View your sales performance and customer portfolio" />

  {#if loading}
    <div class="kpi-grid mb-6" aria-busy="true" aria-label="Loading sales">
      {#each [0, 1, 2, 3] as i (i)}
        <div class="card p-4">
          <div class="skeleton h-3 w-24"></div>
          <div class="skeleton mt-3 h-7 w-20"></div>
          <div class="skeleton mt-2 h-3 w-28"></div>
        </div>
      {/each}
    </div>
  {:else if error}
    <Card>
      <div class="alert-error" role="alert">
        {error}
      </div>
    </Card>
  {:else if data}
    <!-- KPI Cards -->
    <div class="kpi-grid mb-6">
      <KpiCard
        title="Total Sales"
        value={data.summary.totalSales.toString()}
        sublabel="Customers enrolled"
        accent="emerald"
      />
      <KpiCard
        title="Active Loans"
        value={data.summary.activeLoans.toString()}
        sublabel="Currently paying"
        accent="emerald"
      />
      <KpiCard
        title="Down Payments"
        value={formatCurrency(data.summary.totalDownPayments)}
        sublabel="Collected upfront"
        accent="emerald"
      />
      <KpiCard
        title="Total Revenue"
        value={formatCurrency(data.summary.totalRevenue)}
        sublabel="All payments collected"
        accent="emerald"
      />
    </div>

    <!-- Sales List -->
    {#if data.sales.length === 0}
      <Card>
        <div class="flex flex-col items-center justify-center py-12 text-center">
          <svg aria-hidden="true" class="mb-3 h-12 w-12 text-ink-muted" fill="none" viewBox="0 0 24 24" stroke="currentColor" stroke-width="1.5">
            <path stroke-linecap="round" stroke-linejoin="round" d="M9 12l2 2 4-4m6 2a9 9 0 11-18 0 9 9 0 0118 0z" />
          </svg>
          <p class="text-sm font-medium text-ink-primary">No sales yet</p>
          <p class="mt-1 text-xs text-ink-muted">Start enrolling customers to see your sales here</p>
        </div>
      </Card>
    {:else}
      <div class="grid gap-3 sm:gap-4">
        {#each data.sales as sale (sale.id)}
          <Card>
            <div class="flex min-w-0 items-start justify-between gap-4">
              <div class="min-w-0 flex-1">
                <div class="flex min-w-0 flex-wrap items-center gap-2">
                  <h3 class="min-w-0 truncate text-base font-semibold text-ink-primary" title={sale.customerName}>{sale.customerName}</h3>
                  <Badge variant={statusVariant(sale.status)}>{sale.status}</Badge>
                </div>
                <div class="mt-3 grid grid-cols-1 gap-3 text-sm min-[400px]:grid-cols-2 lg:grid-cols-4">
                  <div class="min-w-0">
                    <p class="text-xs text-ink-muted">Device</p>
                    <p class="truncate text-ink-secondary" title={sale.deviceModel}>{sale.deviceModel}</p>
                    <p class="truncate font-mono text-xs text-ink-muted" title={sale.imei}>{sale.imei}</p>
                  </div>
                  <div class="min-w-0">
                    <p class="text-xs text-ink-muted">Plan</p>
                    <p class="truncate text-ink-secondary" title={sale.planName}>{sale.planName}</p>
                    <p class="num text-xs text-ink-muted">{formatCurrency(sale.dailyRate)}/day</p>
                  </div>
                  <div class="min-w-0">
                    <p class="text-xs text-ink-muted">Loan Amount</p>
                    <p class="num text-ink-secondary">{formatCurrency(sale.totalLoanAmount)}</p>
                    <p class="num text-xs text-ink-muted">Paid: {formatCurrency(sale.amountPaid)}</p>
                  </div>
                  <div class="min-w-0">
                    <p class="text-xs text-ink-muted">Remaining</p>
                    <p class="num text-ink-secondary">{formatCurrency(sale.remainingBalance)}</p>
                    <p class="num text-xs text-ink-muted">Due: {formatDate(sale.nextPaymentDueEpochMillis)}</p>
                  </div>
                </div>
                <p class="mt-3 break-words border-t border-edge pt-3 text-xs text-ink-muted">
                  Enrolled on {formatDate(sale.createdAt)} · Down payment: {formatCurrency(sale.downPayment)}
                </p>
              </div>
            </div>
          </Card>
        {/each}
      </div>
    {/if}
  {/if}
</div>
