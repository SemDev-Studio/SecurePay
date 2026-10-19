<script lang="ts">
  import CustomerTable from '$lib/components/CustomerTable.svelte';
  import CustomerDrawer from '$lib/components/CustomerDrawer.svelte';
  import PageHeader from '$lib/components/ui/PageHeader.svelte';
  import TopBar from '$lib/components/layout/TopBar.svelte';
  import { customers } from '$lib/stores/customers';
  import { portfolioMetrics, kpis } from '$lib/stores/portfolio';
  import { formatCurrency } from '$lib/utils/format';
  import { openNewLoan, openProvision } from '$lib/stores/ui';
  import type { Status } from '$lib/types';

  let statusFilter: Status | 'ALL' = 'ALL';
  let search = '';
  let selectedId: string | null = null;

  function selectCustomer(id: string): void {
    selectedId = id;
  }
  function closeDrawer(): void {
    selectedId = null;
  }

  const filters: { id: Status | 'ALL'; label: string; accent: string }[] = [
    { id: 'ALL', label: 'All', accent: 'text-ink-primary' },
    { id: 'ACTIVE', label: 'Active', accent: 'text-emerald' },
    { id: 'WARNING', label: 'Warning', accent: 'text-amber' },
    { id: 'LOCKED', label: 'Locked', accent: 'text-crimson' },
    { id: 'STOLEN', label: 'Stolen', accent: 'text-crimson' }
  ];

  $: counts = {
    ALL: $customers.length,
    ACTIVE: $customers.filter(c => c.status === 'ACTIVE').length,
    WARNING: $customers.filter(c => c.status === 'WARNING').length,
    LOCKED: $customers.filter(c => c.status === 'LOCKED').length,
    STOLEN: $customers.filter(c => c.status === 'STOLEN').length
  };
</script>

<svelte:head>
  <title>Customers · Touch Base</title>
</svelte:head>

<div class="page">
  <TopBar searchPlaceholder="Search by name, IMEI, phone…" />

  <PageHeader
    eyebrow="Portfolio"
    title="Customer Accounts"
    subtitle="Manage payment timers and remote device locks for every financed account."
  >
    <svelte:fragment slot="actions">
      <button type="button" class="btn-outline" on:click={() => openProvision()}>
        <svg class="h-3.5 w-3.5" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" aria-hidden="true">
          <rect x="3" y="3" width="7" height="7" rx="1"/><rect x="14" y="3" width="7" height="7" rx="1"/>
          <rect x="3" y="14" width="7" height="7" rx="1"/><path d="M14 14h3v3M21 14v3M14 21h3M17 17h4v4" stroke-linecap="round"/>
        </svg>
        Provision
      </button>
      <button type="button" class="btn-primary" on:click={() => openNewLoan()}>
        <svg class="h-3.5 w-3.5" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4" aria-hidden="true">
          <path d="M12 5v14M5 12h14" stroke-linecap="round" />
        </svg>
        Enroll customer
      </button>
    </svelte:fragment>
  </PageHeader>

  <div class="kpi-grid">
    <div class="card min-w-0 p-4">
      <p class="kpi-label">Total accounts</p>
      <p class="kpi-value">{$customers.length}</p>
      <p class="kpi-sub">Across all statuses</p>
    </div>
    <div class="card min-w-0 p-4">
      <p class="kpi-label">Active</p>
      <p class="kpi-value !text-emerald">{$kpis.activeNodes}</p>
      <p class="kpi-sub">In good standing</p>
    </div>
    <div class="card min-w-0 p-4">
      <p class="kpi-label">Outstanding</p>
      <p class="kpi-value" title={formatCurrency($portfolioMetrics.totalOutstanding)}>{formatCurrency($portfolioMetrics.totalOutstanding)}</p>
      <p class="kpi-sub">Balance to collect</p>
    </div>
    <div class="card min-w-0 p-4">
      <p class="kpi-label">Paid ratio</p>
      <p class="kpi-value !text-emerald">{Math.round($portfolioMetrics.paidRatio)}%</p>
      <p class="kpi-sub">Of total loaned out</p>
    </div>
  </div>

  <div class="card mt-5 flex flex-col gap-3 p-3 sm:mt-6 sm:p-4 lg:flex-row lg:items-center">
    <div class="-mx-1 flex min-w-0 items-center gap-2 overflow-x-auto px-1 pb-0.5 scrollbar-none lg:flex-wrap lg:overflow-visible" role="group" aria-label="Filter by status">
      {#each filters as f (f.id)}
        <button
          type="button"
          on:click={() => (statusFilter = f.id)}
          aria-pressed={statusFilter === f.id}
          class="filter-pill shrink-0 {statusFilter === f.id ? 'filter-pill-active' : 'filter-pill-idle'}"
        >
          <span class={f.accent}>{f.label}</span>
          <span class="filter-count">{counts[f.id]}</span>
        </button>
      {/each}
    </div>

    <label class="relative flex w-full min-w-0 items-center lg:ml-auto lg:w-72">
      <span class="sr-only">Filter accounts</span>
      <svg class="pointer-events-none absolute left-3 h-3.5 w-3.5 text-ink-muted" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" aria-hidden="true">
        <circle cx="11" cy="11" r="7" />
        <path d="M20 20l-3.5-3.5" stroke-linecap="round" />
      </svg>
      <input
        type="search"
        class="input pl-8"
        placeholder="Filter by name, phone, IMEI…"
        bind:value={search}
      />
    </label>
  </div>

  <div class="mt-4">
    <CustomerTable {statusFilter} {search} onSelect={selectCustomer} />
  </div>
</div>

<CustomerDrawer customerId={selectedId} onClose={closeDrawer} />
