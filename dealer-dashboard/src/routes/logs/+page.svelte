<script lang="ts">
  import PageHeader from '$lib/components/ui/PageHeader.svelte';
  import TopBar from '$lib/components/layout/TopBar.svelte';
  import { listDeviceLogs, clearDeviceLogs, type DeviceLog } from '$lib/api/client';
  import { onMount, onDestroy } from 'svelte';

  let logs: DeviceLog[] = [];
  let loading = false;
  let error: string | null = null;
  let searchQuery = '';
  let levelFilter: 'ALL' | 'ERROR' | 'WARN' | 'INFO' = 'ALL';
  let autoRefresh = true;
  let intervalId: any;

  async function loadLogs(silent = false) {
    if (!silent) {
      loading = true;
    }
    error = null;
    try {
      logs = await listDeviceLogs();
    } catch (err: any) {
      error = err.message || 'Failed to fetch logs';
    } finally {
      if (!silent) {
        loading = false;
      }
    }
  }

  async function handleClearLogs() {
    const ok = window.confirm('Are you sure you want to clear all device logs? This cannot be undone.');
    if (!ok) return;
    loading = true;
    error = null;
    try {
      await clearDeviceLogs();
      logs = [];
    } catch (err: any) {
      error = err.message || 'Failed to clear logs';
    } finally {
      loading = false;
    }
  }

  function startAutoRefresh() {
    stopAutoRefresh();
    intervalId = setInterval(() => {
      loadLogs(true);
    }, 3000);
  }

  function stopAutoRefresh() {
    if (intervalId) {
      clearInterval(intervalId);
      intervalId = null;
    }
  }

  $: if (autoRefresh) {
    startAutoRefresh();
  } else {
    stopAutoRefresh();
  }

  onMount(async () => {
    await loadLogs();
    if (autoRefresh) {
      startAutoRefresh();
    }
  });

  onDestroy(() => {
    stopAutoRefresh();
  });

  $: filteredLogs = logs.filter(log => {
    const q = searchQuery.toLowerCase();
    const matchesSearch = !q ||
      log.tag.toLowerCase().includes(q) ||
      log.message.toLowerCase().includes(q) ||
      (log.imei && log.imei.includes(q)) ||
      (log.customer_name && log.customer_name.toLowerCase().includes(q)) ||
      (log.device_model && log.device_model.toLowerCase().includes(q));
    const matchesLevel = levelFilter === 'ALL' || log.level === levelFilter;
    return matchesSearch && matchesLevel;
  });

  function getLevelClass(level: string): string {
    switch (level) {
      case 'ERROR': return 'chip-crimson';
      case 'WARN': return 'chip-amber';
      case 'INFO': return 'chip-sky';
      default: return 'chip';
    }
  }

  function localTime(epochMs: number): string {
    const ms = epochMs < 1e11 ? epochMs * 1000 : epochMs;
    return new Date(ms).toLocaleString(undefined, {
      year: 'numeric', month: '2-digit', day: '2-digit',
      hour: '2-digit', minute: '2-digit', second: '2-digit',
      hour12: false
    });
  }

  function shortImei(imei: string | null): string {
    if (!imei) return '—';
    return imei.slice(-4);
  }
</script>

<svelte:head>
  <title>Device Logs · Touch Base</title>
</svelte:head>

<div class="page">
  <TopBar showSearch={false} />

  <PageHeader
    eyebrow="Diagnostics"
    title="Device Logs"
    subtitle="Real-time log stream received from financing devices during setup and runtime."
  >
    <div slot="actions" class="flex flex-wrap items-center gap-2">
      <button 
        type="button" 
        class="btn-outline" 
        on:click={() => loadLogs()} 
        disabled={loading}
      >
        {loading ? 'Refreshing...' : 'Refresh'}
      </button>
      <button 
        type="button" 
        class="btn-outline border-crimson/20 text-crimson hover:bg-crimson/10" 
        on:click={handleClearLogs}
        disabled={loading}
      >
        Clear Logs
      </button>
    </div>
  </PageHeader>

  <div class="card mb-5 p-3 sm:mb-6 sm:p-4">
    <div class="flex flex-col gap-3 lg:flex-row lg:items-center lg:justify-between">
      <div class="flex min-w-0 flex-wrap items-center gap-2" role="group" aria-label="Filter by level">
        <button
          type="button"
          class="filter-pill
                 {levelFilter === 'ALL' ? 'border-emerald-300/30 bg-emerald/15 text-emerald' : 'filter-pill-idle'}"
          aria-pressed={levelFilter === 'ALL'}
          on:click={() => levelFilter = 'ALL'}
        >
          All Logs
        </button>
        <button
          type="button"
          class="filter-pill
                 {levelFilter === 'ERROR' ? 'border-crimson/30 bg-crimson/15 text-crimson' : 'filter-pill-idle'}"
          aria-pressed={levelFilter === 'ERROR'}
          on:click={() => levelFilter = 'ERROR'}
        >
          Errors
        </button>
        <button
          type="button"
          class="filter-pill
                 {levelFilter === 'WARN' ? 'border-amber/30 bg-amber/15 text-amber' : 'filter-pill-idle'}"
          aria-pressed={levelFilter === 'WARN'}
          on:click={() => levelFilter = 'WARN'}
        >
          Warnings
        </button>
        <button
          type="button"
          class="filter-pill
                 {levelFilter === 'INFO' ? 'border-sky/30 bg-sky/15 text-sky' : 'filter-pill-idle'}"
          aria-pressed={levelFilter === 'INFO'}
          on:click={() => levelFilter = 'INFO'}
        >
          Info
        </button>
      </div>

      <div class="flex flex-col gap-3 sm:flex-row sm:items-center sm:gap-4">
        <label class="flex shrink-0 cursor-pointer select-none items-center gap-2 whitespace-nowrap text-xs font-medium text-ink-secondary">
          <input 
            type="checkbox" 
            bind:checked={autoRefresh} 
            class="h-4 w-4 rounded border-edge text-emerald focus:ring-emerald"
          />
          Auto-refresh (3s)
        </label>

        <label class="relative flex w-full min-w-0 items-center sm:w-64">
          <span class="sr-only">Filter logs</span>
          <svg class="pointer-events-none absolute left-3 h-3.5 w-3.5 text-ink-muted" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" aria-hidden="true">
            <circle cx="11" cy="11" r="7" />
            <path d="M20 20l-3.5-3.5" stroke-linecap="round" />
          </svg>
          <input
            type="search"
            placeholder="Filter logs (tag, message)…"
            bind:value={searchQuery}
            class="input pl-8"
          />
        </label>
      </div>
    </div>
  </div>

  {#if error}
    <div class="alert-error mb-6" role="alert">
      {error}
    </div>
  {/if}

  <div class="card overflow-hidden">
    <div class="table-wrap">
      <table class="data-table min-w-[900px] table-fixed">
        <thead>
          <tr>
            <th class="w-44">Time (local)</th>
            <th class="w-24">Level</th>
            <th class="w-16">Dev</th>
            <th class="w-40">Customer</th>
            <th class="w-48">Tag</th>
            <th>Message</th>
          </tr>
        </thead>
        <tbody>
          {#if filteredLogs.length === 0}
            <tr>
              <td colspan="6" class="px-6 py-16 text-center text-ink-muted">
                {#if loading}
                  Streaming device logs...
                {:else if searchQuery || levelFilter !== 'ALL'}
                  No logs matching active filters.
                {:else}
                  No logs recorded yet. Once a device with the new client app starts provisioning, its diagnostic logs will appear here in real-time.
                {/if}
              </td>
            </tr>
          {:else}
            {#each filteredLogs as log (log.id)}
              <tr class="transition-colors hover:bg-hover align-top border-b border-edge-subtle last:border-b-0">
                <td class="font-mono text-2xs text-ink-secondary whitespace-nowrap pt-3" title={log.time.toString()}>
                  {localTime(log.time)}
                </td>
                <td class="pt-2">
                  <span class={getLevelClass(log.level)}>{log.level}</span>
                </td>
                <td class="font-mono text-2xs text-ink-muted pt-3" title={log.imei ?? ''}>
                  {shortImei(log.imei)}
                </td>
                <td class="pt-3 text-xs text-ink-primary" title={log.customer_name ?? ''}>
                  {#if log.customer_name}
                    <span class="block truncate font-medium">{log.customer_name}</span>
                    {#if log.device_model}
                      <span class="block truncate text-2xs text-ink-muted" title={log.device_model}>{log.device_model}</span>
                    {/if}
                  {:else}
                    <span class="text-ink-muted">—</span>
                  {/if}
                </td>
                <td class="font-mono text-2xs font-semibold text-ink-primary pt-3 break-all">
                  {log.tag}
                </td>
                <td class="font-mono text-xs text-ink-secondary pt-3 pb-3 whitespace-pre-wrap break-all select-text selection:bg-emerald/30 selection:text-ink-primary">
                  {log.message}
                </td>
              </tr>
            {/each}
          {/if}
        </tbody>
      </table>
    </div>
  </div>
</div>
