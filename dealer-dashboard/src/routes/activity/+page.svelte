<script lang="ts">
  import PageHeader from '$lib/components/ui/PageHeader.svelte';
  import TopBar from '$lib/components/layout/TopBar.svelte';
  import { listActivity, type ActivityRow } from '$lib/api/client';
  import { onMount, onDestroy } from 'svelte';

  const FILTERS: { label: string; value: string }[] = [
    { label: 'All activity', value: '' },
    { label: 'Logins', value: 'LOGIN' },
    { label: 'Customers', value: 'CUSTOMER_CREATED' },
    { label: 'Payments', value: 'PAYMENT_RECORDED' },
    { label: 'Devices', value: 'DEVICE_REGISTERED' },
    { label: 'Edits & deletions', value: 'EDITS' },
    { label: 'Applications', value: 'APPLICATIONS' }
  ];

  let rows: ActivityRow[] = [];
  let loading = true;
  let error: string | null = null;
  let filter = '';
  let searchQuery = '';
  let intervalId: ReturnType<typeof setInterval> | undefined;

  async function load(silent = false) {
    if (!silent) loading = true;
    error = null;
    try {
      const serverAction = filter === 'EDITS' || filter === 'APPLICATIONS' ? '' : filter;
      const data = await listActivity({ limit: 300, action: serverAction || undefined, q: searchQuery || undefined });
      rows = filter === 'EDITS'
        ? data.filter((r) => r.action === 'CUSTOMER_EDITED' || r.action === 'CUSTOMER_DELETED')
        : filter === 'APPLICATIONS'
          ? data.filter((r) => r.action === 'AGENT_APPROVED' || r.action === 'AGENT_REJECTED')
          : data;
    } catch (err) {
      error = err instanceof Error ? err.message : 'Failed to load activity';
    } finally {
      if (!silent) loading = false;
    }
  }

  onMount(() => {
    load();
    intervalId = setInterval(() => load(true), 15000);
  });

  onDestroy(() => {
    if (intervalId) clearInterval(intervalId);
  });

  function setFilter(value: string) {
    filter = value;
    load();
  }

  let searchTimer: ReturnType<typeof setTimeout> | undefined;
  function onSearchInput() {
    if (searchTimer) clearTimeout(searchTimer);
    searchTimer = setTimeout(() => load(), 300);
  }

  function formatTime(ts: number): string {
    const ms = ts < 1e11 ? ts * 1000 : ts;
    return new Date(ms).toLocaleString('en-GB', {
      day: '2-digit',
      month: 'long',
      year: 'numeric',
      hour: '2-digit',
      minute: '2-digit',
      hour12: false
    });
  }

  function actionLabel(action: string): string {
    switch (action) {
      case 'LOGIN': return 'Signed in';
      case 'CUSTOMER_CREATED': return 'Customer created';
      case 'CUSTOMER_EDITED': return 'Customer edited';
      case 'CUSTOMER_DELETED': return 'Customer deleted';
      case 'PAYMENT_RECORDED': return 'Payment recorded';
      case 'PAYMENT_VOIDED': return 'Duplicate payment removed';
      case 'DEVICE_REGISTERED': return 'Device registered';
      case 'AGENT_APPROVED': return 'Application approved';
      case 'AGENT_REJECTED': return 'Application rejected';
      default: return action;
    }
  }

  function actionTone(action: string): string {
    switch (action) {
      case 'CUSTOMER_CREATED': return 'bg-emerald/15 text-emerald';
      case 'PAYMENT_RECORDED': return 'bg-amber/15 text-amber';
      case 'DEVICE_REGISTERED': return 'bg-sky/15 text-sky';
      case 'LOGIN': return 'bg-surface-100 text-ink-secondary';
      case 'AGENT_APPROVED': return 'bg-emerald/15 text-emerald';
      case 'AGENT_REJECTED':
      case 'PAYMENT_VOIDED':
      case 'CUSTOMER_DELETED': return 'bg-crimson/15 text-crimson';
      default: return 'bg-surface-100 text-ink-secondary';
    }
  }

  function mapsUrl(lat: number | null, lng: number | null): string | null {
    if (lat == null || lng == null) return null;
    return `https://www.google.com/maps?q=${lat},${lng}`;
  }
</script>

<svelte:head>
  <title>Agent Activity · Touch Base</title>
</svelte:head>

<div class="page">
  <TopBar showSearch={false} />

  <PageHeader
    eyebrow="Accountability"
    title="Agent Activity"
    subtitle="Every key action your team performs — logins, customer registrations, payments, device registrations, edits and application decisions — with time, branch and GPS context when available."
  >
    <div slot="actions" class="flex flex-wrap items-center gap-2">
      <button type="button" class="btn-outline" on:click={() => load()} disabled={loading}>
        <svg class="h-3.5 w-3.5 {loading ? 'animate-spin' : ''}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" aria-hidden="true">
          <path d="M4 4v6h6M20 20v-6h-6M4 10a8 8 0 0114-3m2 7a8 8 0 01-14 3" stroke-linecap="round" stroke-linejoin="round" />
        </svg>
        {loading ? 'Refreshing…' : 'Refresh'}
      </button>
    </div>
  </PageHeader>

  <div class="card mb-5 p-3 sm:mb-6 sm:p-4">
    <div class="flex flex-col gap-3 lg:flex-row lg:items-center lg:justify-between">
      <div class="flex min-w-0 flex-wrap items-center gap-2" role="group" aria-label="Filter activity">
        {#each FILTERS as item (item.value)}
          <button
            type="button"
            aria-pressed={filter === item.value}
            class="filter-pill {filter === item.value ? 'border-amber/30 bg-amber/15 text-amber' : 'filter-pill-idle'}"
            on:click={() => setFilter(item.value)}
          >
            {item.label}
          </button>
        {/each}
      </div>
      <label class="relative flex w-full min-w-0 items-center lg:w-72 lg:shrink-0">
        <span class="sr-only">Search activity</span>
        <svg class="pointer-events-none absolute left-3 h-3.5 w-3.5 text-ink-muted" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" aria-hidden="true">
          <circle cx="11" cy="11" r="7" />
          <path d="M20 20l-3.5-3.5" stroke-linecap="round" />
        </svg>
        <input
          type="search"
          placeholder="Search agent, customer, IMEI…"
          bind:value={searchQuery}
          on:input={onSearchInput}
          class="input pl-8"
        />
      </label>
    </div>
  </div>

  <div class="card overflow-hidden">
    {#if loading && rows.length === 0}
      <ul class="divide-y divide-edge" aria-busy="true" aria-label="Loading activity">
        {#each [0, 1, 2, 3, 4] as i (i)}
          <li class="flex items-center gap-4 px-5 py-4">
            <div class="skeleton h-4 w-32"></div>
            <div class="skeleton h-5 w-24 rounded-md"></div>
            <div class="skeleton hidden h-4 flex-1 md:block"></div>
          </li>
        {/each}
      </ul>
    {:else if error}
      <div class="empty-state">
        <p class="text-sm text-crimson" role="alert">{error}</p>
        <button type="button" class="btn-outline btn-sm mt-1" on:click={() => load()}>Try again</button>
      </div>
    {:else if rows.length === 0}
      <div class="empty-state">
        <span class="empty-state-icon">
          <svg class="h-5 w-5" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" aria-hidden="true"><path d="M12 8v4l3 3m6-3a9 9 0 11-18 0 9 9 0 0118 0z" stroke-linecap="round" stroke-linejoin="round" /></svg>
        </span>
        <p class="text-sm font-medium text-ink-primary">No activity yet</p>
        <p class="text-xs text-ink-muted">Actions performed by agents will appear here as they happen.</p>
      </div>
    {:else}
      <!-- Header row (desktop) -->
      <div class="hidden md:grid md:grid-cols-[minmax(0,1.1fr)_minmax(0,0.9fr)_minmax(0,1.6fr)_minmax(0,1fr)_minmax(0,0.9fr)] gap-3 border-b border-edge bg-surface-50 px-5 py-3 text-[11px] font-semibold uppercase tracking-wider text-ink-muted">
        <span>Agent</span>
        <span>Action</span>
        <span>Details</span>
        <span>Customer</span>
        <span>Time · Location</span>
      </div>
      <ul class="divide-y divide-edge">
        {#each rows as row (row.id)}
          <li class="grid min-w-0 gap-2 px-4 py-4 transition-colors hover:bg-hover sm:px-5 md:grid-cols-[minmax(0,1.1fr)_minmax(0,0.9fr)_minmax(0,1.6fr)_minmax(0,1fr)_minmax(0,0.9fr)] md:gap-3 md:items-start">
            <div class="min-w-0">
              <p class="truncate text-sm font-semibold text-ink-primary" title={row.actorName}>{row.actorName}</p>
              <p class="truncate text-[11px] uppercase tracking-wide text-ink-muted">{row.actorRole.replace(/_/g, ' ')}</p>
            </div>
            <div class="min-w-0">
              <span class="inline-block max-w-full truncate rounded-md px-2 py-1 text-[11px] font-semibold {actionTone(row.action)}">
                {actionLabel(row.action)}
              </span>
            </div>
            <div class="min-w-0">
              <p class="text-sm text-ink-primary break-words">{row.details}</p>
              {#if row.imei}
                <p class="mt-0.5 break-all font-mono text-[11px] text-ink-muted">IMEI {row.imei}</p>
              {/if}
            </div>
            <div class="min-w-0">
              {#if row.customerName}
                <p class="truncate text-sm text-ink-primary" title={row.customerName}><span class="text-ink-muted md:hidden">Customer: </span>{row.customerName}</p>
              {:else}
                <p class="hidden text-sm text-ink-muted md:block">—</p>
              {/if}
            </div>
            <div class="min-w-0">
              <p class="text-xs text-ink-secondary">{formatTime(row.createdAt)}</p>
              <p class="mt-0.5 flex min-w-0 flex-wrap items-center gap-1 text-[11px] text-ink-muted">
                <span class="min-w-0 truncate" title={row.branchName || 'No branch'}>{row.branchName || 'No branch'}</span>
                {#if mapsUrl(row.latitude, row.longitude)}
                  ·
                  <a
                    href={mapsUrl(row.latitude, row.longitude)}
                    target="_blank"
                    rel="noreferrer"
                    class="inline-flex shrink-0 items-center gap-0.5 text-sky hover:underline"
                  >
                    <svg class="h-3 w-3" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8">
                      <path d="M12 21s-7-5.1-7-11a7 7 0 1114 0c0 5.9-7 11-7 11z" />
                      <circle cx="12" cy="10" r="2.6" />
                    </svg>
                    GPS
                  </a>
                {/if}
              </p>
            </div>
          </li>
        {/each}
      </ul>
    {/if}
  </div>
</div>
