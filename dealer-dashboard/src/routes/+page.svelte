<script lang="ts">
  import PageHeader from '$lib/components/ui/PageHeader.svelte';
  import TopBar from '$lib/components/layout/TopBar.svelte';
  import KpiCard from '$lib/components/ui/KpiCard.svelte';
  import Donut from '$lib/components/charts/Donut.svelte';
  import BarChart from '$lib/components/charts/BarChart.svelte';
  import AreaChart from '$lib/components/charts/AreaChart.svelte';
  import Gauge from '$lib/components/charts/Gauge.svelte';
  import StatusBadge from '$lib/components/ui/StatusBadge.svelte';
  import { portfolioMetrics, kpis } from '$lib/stores/portfolio';
  import { customers } from '$lib/stores/customers';
  import { formatCurrency, formatRelative } from '$lib/utils/format';
  import { openNewLoan, openAddDevice, openProvision } from '$lib/stores/ui';
  import { derived } from 'svelte/store';

  const recentActivity = derived(customers, ($c) => {
    return [...$c]
      .sort((a, b) => b.nextPaymentDueEpochMillis - a.nextPaymentDueEpochMillis)
      .slice(0, 5)
      .map((c) => ({
        id: c.id,
        name: c.customerName,
        amount: c.dailyRate,
        ms: c.nextPaymentDueEpochMillis,
        status: c.status
      }));
  });

  const today = new Date().toLocaleDateString('en-GH', {
    weekday: 'long',
    day: 'numeric',
    month: 'long',
    year: 'numeric'
  });

  function statusColor(status: string) {
    if (status === 'LOCKED') return '#DC2626';
    if (status === 'WARNING') return '#F59E0B';
    return '#10B981';
  }
  function statusBg(status: string) {
    if (status === 'LOCKED') return 'rgba(220,38,38,0.12)';
    if (status === 'WARNING') return 'rgba(245,158,11,0.12)';
    return 'rgba(16,185,129,0.12)';
  }
  function initials(name: string) {
    return (name || '?').split(' ').filter(Boolean).map(p => p[0]).join('').slice(0, 2).toUpperCase();
  }

  /** Compact axis label for pesewa amounts: 125000 → "1.3k" (cedis). */
  function compactCedis(minor: number): string {
    const c = minor / 100;
    if (Math.abs(c) >= 1000) return `${(c / 1000).toFixed(Math.abs(c) >= 10000 ? 0 : 1)}k`;
    return c.toFixed(0);
  }
</script>

<svelte:head><title>Overview · Touch Base</title></svelte:head>

<div class="page">
  <TopBar searchPlaceholder="Search customers, IMEI, transactions…" />

  <PageHeader
    eyebrow="Today · {today}"
    title="Portfolio Overview"
    subtitle="Real-time device financing health across your fleet."
  >
    <svelte:fragment slot="actions">
      <button type="button" class="btn-outline" on:click={() => openAddDevice()}>
        <svg class="h-4 w-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" aria-hidden="true">
          <rect x="5" y="2" width="14" height="20" rx="2"/><path d="M12 18h.01"/>
        </svg>
        Add device
      </button>
      <button type="button" class="btn-outline" on:click={() => openProvision()}>
        <svg class="h-4 w-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" aria-hidden="true">
          <rect x="3" y="3" width="7" height="7" rx="1"/><rect x="14" y="3" width="7" height="7" rx="1"/>
          <rect x="3" y="14" width="7" height="7" rx="1"/><path d="M14 14h3v3M21 14v3M14 21h3M17 17h4v4"/>
        </svg>
        Provision
      </button>
      <button type="button" class="btn-primary" on:click={() => openNewLoan()}>
        <svg class="h-4 w-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4" aria-hidden="true">
          <path d="M12 5v14M5 12h14" stroke-linecap="round" />
        </svg>
        Enroll customer
      </button>
    </svelte:fragment>
  </PageHeader>

  {#if $portfolioMetrics}
    {@const m = $portfolioMetrics}
    {@const weekTotal = m.collectionSeries.slice(-7).reduce((s, x) => s + x.value, 0)}

    <div class="kpi-grid">
      <div class="card flex min-w-0 flex-col justify-between p-4 transition-colors hover:border-edge-strong sm:p-5">
        <div class="flex items-center justify-between gap-3">
          <p class="kpi-label">Active devices</p>
          <div class="flex h-8 w-8 shrink-0 items-center justify-center rounded-lg bg-emerald/10 text-emerald" aria-hidden="true">
            <svg class="h-4 w-4" fill="none" viewBox="0 0 24 24" stroke="currentColor" stroke-width="2">
              <path stroke-linecap="round" stroke-linejoin="round" d="M12 18h.01M5 2h14a2 2 0 012 2v16a2 2 0 01-2 2H5a2 2 0 01-2-2V4a2 2 0 012-2z" />
            </svg>
          </div>
        </div>
        <div class="mt-3 min-w-0">
          <p class="kpi-value">{$kpis.activeNodes}</p>
          <p class="kpi-sub">In good standing</p>
        </div>
      </div>

      <div class="card flex min-w-0 flex-col justify-between p-4 transition-colors hover:border-edge-strong sm:p-5">
        <div class="flex items-center justify-between gap-3">
          <p class="kpi-label">Approaching due</p>
          <div class="flex h-8 w-8 shrink-0 items-center justify-center rounded-lg bg-amber/10 text-amber" aria-hidden="true">
            <svg class="h-4 w-4" fill="none" viewBox="0 0 24 24" stroke="currentColor" stroke-width="2">
              <path stroke-linecap="round" stroke-linejoin="round" d="M12 8v4l3 3m6-3a9 9 0 11-18 0 9 9 0 0118 0z" />
            </svg>
          </div>
        </div>
        <div class="mt-3 min-w-0">
          <p class="kpi-value !text-amber">{$kpis.warningCount}</p>
          <p class="kpi-sub">Within 24 hours</p>
        </div>
      </div>

      <div class="card flex min-w-0 flex-col justify-between p-4 transition-colors hover:border-edge-strong sm:p-5">
        <div class="flex items-center justify-between gap-3">
          <p class="kpi-label">Locked / Overdue</p>
          <div class="flex h-8 w-8 shrink-0 items-center justify-center rounded-lg bg-crimson/10 text-crimson" aria-hidden="true">
            <svg class="h-4 w-4" fill="none" viewBox="0 0 24 24" stroke="currentColor" stroke-width="2">
              <path stroke-linecap="round" stroke-linejoin="round" d="M12 15v2m-6 4h12a2 2 0 002-2v-6a2 2 0 00-2-2H6a2 2 0 00-2 2v6a2 2 0 002 2zm10-10V7a4 4 0 00-8 0v4h8z" />
            </svg>
          </div>
        </div>
        <div class="mt-3 min-w-0">
          <p class="kpi-value !text-crimson">{$kpis.lockedCount}</p>
          <p class="kpi-sub">Past due date</p>
        </div>
      </div>

      <div class="card flex min-w-0 flex-col justify-between p-4 transition-colors hover:border-edge-strong sm:p-5">
        <div class="flex items-center justify-between gap-3">
          <p class="kpi-label">Outstanding</p>
          <div class="flex h-8 w-8 shrink-0 items-center justify-center rounded-lg bg-brand-soft text-brand" aria-hidden="true">
            <svg class="h-4 w-4" fill="none" viewBox="0 0 24 24" stroke="currentColor" stroke-width="2">
              <path stroke-linecap="round" stroke-linejoin="round" d="M12 8c-1.657 0-3 .895-3 2s1.343 2 3 2 3 .895 3 2-1.343 2-3 2m0-8c1.11 0 2.08.402 2.599 1M12 8V7m0 1v8m0 0v1m0-1c-1.11 0-2.08-.402-2.599-1M21 12a9 9 0 11-18 0 9 9 0 0118 0z" />
            </svg>
          </div>
        </div>
        <div class="mt-3 min-w-0">
          <p class="kpi-value" title={formatCurrency(m.totalOutstanding)}>{formatCurrency(m.totalOutstanding)}</p>
          <p class="kpi-sub">{m.totalAccounts} financed devices</p>
        </div>
      </div>
    </div>

    <div class="mt-4 grid grid-cols-1 gap-4 sm:mt-5 sm:gap-5 md:grid-cols-2 xl:grid-cols-3">
      <div class="card flex min-w-0 flex-col p-4 sm:p-5">
        <div class="min-w-0">
          <p class="section-title">Portfolio Health</p>
          <p class="mt-1 text-xs text-ink-muted">Weighted by status mix + paid ratio</p>
        </div>
        <div class="my-auto flex justify-center py-4">
          <Gauge
            percent={m.health}
            label={m.health >= 70 ? 'Strong' : m.health >= 50 ? 'Watch' : 'At risk'}
            color={m.health >= 70 ? '#10B981' : m.health >= 50 ? '#F59E0B' : '#DC2626'}
            caption="0% = critical · 100% = optimal"
          />
        </div>
      </div>

      <div class="card flex min-w-0 flex-col p-4 sm:p-5">
        <div class="card-header">
          <div>
            <p class="section-title">Status mix</p>
            <p class="mt-1 text-xs text-ink-muted">Live count by state</p>
          </div>
          <span class="chip tabular-nums">{m.totalAccounts} total</span>
        </div>
        <div class="my-auto py-4">
          <Donut
            segments={[
              { label: 'Active', value: $kpis.activeNodes, color: '#10B981' },
              { label: 'Warning', value: $kpis.warningCount, color: '#F59E0B' },
              { label: 'Locked', value: $kpis.lockedCount, color: '#DC2626' }
            ]}
            size={168}
            stroke={20}
            gap={3}
            centerTitle={m.totalAccounts.toString()}
            centerSubtitle="accounts"
            legendValues
          />
        </div>
      </div>

      <div class="card flex min-w-0 flex-col p-4 sm:p-5 md:col-span-2 xl:col-span-1">
        <div class="card-header">
          <div>
            <p class="section-title">Daily collections</p>
            <p class="mt-1 text-xs text-ink-muted">Last 14 days · GHS</p>
          </div>
          <span class="chip-emerald tabular-nums" title="Collected in the last 7 days">
            <span class="mr-0.5 inline-block h-1.5 w-1.5 rounded-full bg-emerald" aria-hidden="true"></span>
            {formatCurrency(weekTotal)} / 7d
          </span>
        </div>
        <div class="my-auto pt-4">
          <AreaChart values={m.collectionSeries} color="#10B981" height={180} formatY={compactCedis} />
        </div>
      </div>
    </div>

    <div class="mt-4 grid grid-cols-1 gap-4 sm:mt-5 sm:gap-5 lg:grid-cols-3">
      <div class="card min-w-0 p-4 sm:p-5 lg:col-span-2">
        <div class="card-header">
          <div>
            <p class="section-title">Next due</p>
            <p class="mt-1 text-xs text-ink-muted">Upcoming payments needing attention</p>
          </div>
          <a href="/customers" class="shrink-0 text-xs font-medium text-emerald hover:underline">View all</a>
        </div>
        {#if m.upcoming.length === 0}
          <div class="empty-state !py-8">
            <p class="text-sm text-ink-secondary">No upcoming payments.</p>
          </div>
        {:else}
          <ul class="mt-4 divide-y divide-edge">
            {#each m.upcoming as u (u.id)}
              <li class="flex min-w-0 items-center gap-3 py-3 first:pt-0 last:pb-0">
                <span class="flex h-9 w-9 shrink-0 items-center justify-center rounded-lg text-xs font-semibold text-white" style="background: {statusColor(u.status)};" aria-hidden="true">
                  {initials(u.name)}
                </span>
                <div class="min-w-0 flex-1">
                  <p class="truncate text-sm font-medium text-ink-primary" title={u.name}>{u.name}</p>
                  <p class="truncate text-xs text-ink-muted"><span class="num">{formatRelative(u.ms)}</span> · <span class="num">{formatCurrency(u.amount)}</span></p>
                </div>
                <StatusBadge status={u.status} size="sm" />
              </li>
            {/each}
          </ul>
        {/if}
      </div>

      <div class="card min-w-0 p-4 sm:p-5">
        <p class="section-title">Quick actions</p>
        <div class="mt-3 grid grid-cols-2 gap-2">
          <button type="button" class="min-w-0 rounded-lg border border-edge bg-surface-100 p-3 text-left transition hover:border-edge-strong hover:bg-hover" on:click={() => openNewLoan()}>
            <svg class="mb-1.5 h-5 w-5 text-emerald" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" aria-hidden="true"><path d="M12 5v14M5 12h14" stroke-linecap="round"/></svg>
            <p class="truncate text-sm font-medium text-ink-primary">Enroll customer</p>
            <p class="truncate text-[11px] text-ink-muted">New financing plan</p>
          </button>
          <button type="button" class="min-w-0 rounded-lg border border-edge bg-surface-100 p-3 text-left transition hover:border-edge-strong hover:bg-hover" on:click={() => openProvision()}>
            <svg class="mb-1.5 h-5 w-5 text-emerald" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" aria-hidden="true"><rect x="3" y="3" width="7" height="7" rx="1"/><rect x="14" y="3" width="7" height="7" rx="1"/><rect x="3" y="14" width="7" height="7" rx="1"/><path d="M14 14h3v3M21 14v3M14 21h3M17 17h4v4"/></svg>
            <p class="truncate text-sm font-medium text-ink-primary">Provision</p>
            <p class="truncate text-[11px] text-ink-muted">Generate QR</p>
          </button>
          <button type="button" class="min-w-0 rounded-lg border border-edge bg-surface-100 p-3 text-left transition hover:border-edge-strong hover:bg-hover" on:click={() => openAddDevice()}>
            <svg class="mb-1.5 h-5 w-5 text-emerald" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" aria-hidden="true"><rect x="5" y="2" width="14" height="20" rx="2"/><path d="M12 18h.01"/></svg>
            <p class="truncate text-sm font-medium text-ink-primary">Add device</p>
            <p class="truncate text-[11px] text-ink-muted">Add IMEI</p>
          </button>
          <a href="/ledger" class="min-w-0 rounded-lg border border-edge bg-surface-100 p-3 text-left transition hover:border-edge-strong hover:bg-hover">
            <svg class="mb-1.5 h-5 w-5 text-emerald" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" aria-hidden="true"><path d="M9 7h6M9 11h6M9 15h4M5 21h14a2 2 0 002-2V5a2 2 0 00-2-2H5a2 2 0 00-2 2v14a2 2 0 002 2z"/></svg>
            <p class="truncate text-sm font-medium text-ink-primary">Record payment</p>
            <p class="truncate text-[11px] text-ink-muted">Open ledger</p>
          </a>
        </div>
      </div>
    </div>

    <div class="card mt-4 min-w-0 p-4 sm:mt-5 sm:p-5">
      <p class="section-title">Recent activity</p>
      <p class="mt-1 text-xs text-ink-muted">Latest account status changes</p>
      {#if $recentActivity.length === 0}
        <div class="empty-state !py-8">
          <p class="text-sm text-ink-secondary">No account activity yet.</p>
        </div>
      {:else}
        <ul class="mt-4 divide-y divide-edge">
          {#each $recentActivity as a (a.id)}
            <li class="flex min-w-0 items-center gap-3 py-3 first:pt-0 last:pb-0">
              <span class="flex h-8 w-8 shrink-0 items-center justify-center rounded-full" style="background: {statusBg(a.status)};" aria-hidden="true">
                <span class="h-2 w-2 rounded-full" style="background: {statusColor(a.status)};"></span>
              </span>
              <div class="min-w-0 flex-1">
                <p class="truncate text-sm text-ink-primary" title={a.name}>
                  <span class="font-medium">{a.name}</span>
                  {#if a.status === 'LOCKED'}
                    <span class="text-ink-muted"> · missed payment · locked</span>
                  {:else if a.status === 'WARNING'}
                    <span class="text-ink-muted"> · approaching due</span>
                  {:else}
                    <span class="text-ink-muted"> · on track</span>
                  {/if}
                </p>
                <p class="truncate text-xs text-ink-muted"><span class="num">{formatCurrency(a.amount)}</span> · <span class="num">{a.ms > 0 ? formatRelative(a.ms) : 'past due'}</span></p>
              </div>
              <StatusBadge status={a.status} size="sm" />
            </li>
          {/each}
        </ul>
      {/if}
    </div>
  {:else}
    <div class="kpi-grid" aria-busy="true" aria-label="Loading overview">
      {#each [0, 1, 2, 3] as i (i)}
        <div class="card p-5">
          <div class="skeleton h-3 w-24"></div>
          <div class="skeleton mt-4 h-7 w-20"></div>
          <div class="skeleton mt-2 h-3 w-28"></div>
        </div>
      {/each}
    </div>
    <div class="mt-5 grid grid-cols-1 gap-5 md:grid-cols-2 xl:grid-cols-3">
      {#each [0, 1, 2] as i (i)}
        <div class="card p-5">
          <div class="skeleton h-3 w-28"></div>
          <div class="skeleton mt-6 h-40 w-full rounded-lg"></div>
        </div>
      {/each}
    </div>
  {/if}
</div>
