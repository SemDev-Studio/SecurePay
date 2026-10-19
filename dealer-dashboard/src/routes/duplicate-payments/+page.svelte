<script lang="ts">
  import { onMount } from 'svelte';
  import PageHeader from '$lib/components/ui/PageHeader.svelte';
  import TopBar from '$lib/components/layout/TopBar.svelte';
  import { dealer } from '$lib/stores/auth';
  import {
    listDuplicatePayments,
    fixExactDuplicatePayments,
    voidDuplicatePayments,
    type DuplicateGroup,
    type DuplicateReport,
    type VoidReport
  } from '$lib/api/client';
  import { formatCurrency, formatDateTime } from '$lib/utils/format';

  let report: DuplicateReport | null = null;
  let loading = true;
  let error: string | null = null;
  let busy = false;
  let result: VoidReport | null = null;
  let tab: 'exact' | 'suspected' = 'exact';
  let selected = new Set<string>();

  $: isAdmin = $dealer ? $dealer.role !== 'AGENT' : false;
  $: groups = (report?.groups ?? []).filter((g) => g.kind === tab);
  $: selectedTotal = (report?.groups ?? [])
    .flatMap((g) => g.extras)
    .filter((e) => selected.has(e.id))
    .reduce((s, e) => s + e.amount, 0);

  onMount(load);

  async function load() {
    loading = true;
    error = null;
    try {
      report = await listDuplicatePayments();
      if (report.summary.exactGroups === 0 && report.summary.suspectedGroups > 0) tab = 'suspected';
    } catch (e) {
      error = e instanceof Error ? e.message : 'Failed to load';
    } finally {
      loading = false;
    }
  }

  async function fixExact() {
    if (!report) return;
    const n = report.groups.filter((g) => g.kind === 'exact').reduce((s, g) => s + g.extras.length, 0);
    if (!confirm(`Remove ${n} duplicate Paystack credit(s) totalling ${formatCurrency(report.summary.exactExcess)}?\n\nThe original payment of each reference is kept. Customer balances and due dates are corrected, and every change is written to the activity log.`)) return;
    busy = true; error = null; result = null;
    try {
      result = await fixExactDuplicatePayments();
      selected = new Set();
      await load();
    } catch (e) {
      error = e instanceof Error ? e.message : 'Fix failed';
    } finally {
      busy = false;
    }
  }

  async function voidSelected() {
    if (selected.size === 0) return;
    if (!confirm(`Void ${selected.size} selected payment(s) totalling ${formatCurrency(selectedTotal)}?\n\nOnly do this after confirming with the agent/customer that the money was received once.`)) return;
    busy = true; error = null; result = null;
    try {
      result = await voidDuplicatePayments([...selected]);
      selected = new Set();
      await load();
    } catch (e) {
      error = e instanceof Error ? e.message : 'Void failed';
    } finally {
      busy = false;
    }
  }

  function toggle(id: string) {
    const next = new Set(selected);
    if (next.has(id)) next.delete(id); else next.add(id);
    selected = next;
  }

  function toggleGroup(g: DuplicateGroup) {
    const next = new Set(selected);
    const all = g.extras.every((e) => next.has(e.id));
    for (const e of g.extras) {
      if (all) next.delete(e.id); else next.add(e.id);
    }
    selected = next;
  }

  function cleanRef(ref: string | null): string {
    if (!ref) return '—';
    return ref.replace(/^paystack:/i, '');
  }

  function methodLabel(m: string): string {
    const k = m.toUpperCase().replace(/[-\s]/g, '_');
    if (k === 'MOBILE_MONEY') return 'Mobile money';
    return k.charAt(0) + k.slice(1).toLowerCase();
  }

  function gap(a: number, b: number): string {
    const s = Math.max(0, Math.round((b - a) / 1000));
    if (s < 60) return `${s}s later`;
    if (s < 3600) return `${Math.round(s / 60)} min later`;
    return `${Math.round(s / 3600)} h later`;
  }
</script>

<svelte:head><title>Duplicate Payments · Touch Base</title></svelte:head>

<div class="page">
  <TopBar searchPlaceholder="Search…" />
  <PageHeader
    eyebrow="Finance · Integrity"
    title="Duplicate Payments"
    subtitle="Payments that were credited more than once. Exact duplicates share a Paystack reference and are safe to remove; suspected twins are identical manual entries recorded minutes apart and need a human check."
  >
    <svelte:fragment slot="actions">
      <button type="button" class="btn-outline" on:click={load} disabled={loading || busy}>{loading ? 'Scanning…' : 'Re-scan'}</button>
    </svelte:fragment>
  </PageHeader>

  {#if !isAdmin}
    <div class="card p-8 text-center text-sm text-ink-muted">Only administrators can review duplicate payments.</div>
  {:else}
    {#if error}
      <div class="mb-4 alert-error" role="alert">{error}</div>
    {/if}
    {#if result}
      <div class="mb-4 break-words rounded-lg border border-emerald/20 bg-emerald/10 px-4 py-3 text-sm text-emerald" role="status">
        Removed {result.voided} duplicate payment(s); customer balances reduced by {formatCurrency(result.balanceCorrected)} in total.
        {#if result.failed.length}<span class="block text-crimson">{result.failed.length} could not be removed: {result.failed.map((f) => f.error).join('; ')}</span>{/if}
        {#each result.warnings as w}<span class="block text-amber">{w.warning}</span>{/each}
      </div>
    {/if}

    <div class="mb-5 grid grid-cols-1 gap-3 sm:grid-cols-2">
      <button
        type="button"
        aria-pressed={tab === 'exact'}
        class="card card-hover min-w-0 p-4 text-left {tab === 'exact' ? 'ring-2 ring-[var(--brand)]' : ''}"
        on:click={() => (tab = 'exact')}
      >
        <p class="truncate text-xs font-medium uppercase tracking-wide text-ink-muted">Exact duplicates</p>
        <p class="mt-1 text-2xl font-semibold text-ink-primary tabular-nums">{report?.summary.exactGroups ?? '—'}</p>
        <p class="mt-0.5 truncate text-sm text-ink-secondary">Over-credited <span class="num">{formatCurrency(report?.summary.exactExcess ?? 0)}</span></p>
      </button>
      <button
        type="button"
        aria-pressed={tab === 'suspected'}
        class="card card-hover min-w-0 p-4 text-left {tab === 'suspected' ? 'ring-2 ring-[var(--brand)]' : ''}"
        on:click={() => (tab = 'suspected')}
      >
        <p class="truncate text-xs font-medium uppercase tracking-wide text-ink-muted">Suspected twins</p>
        <p class="mt-1 text-2xl font-semibold text-ink-primary tabular-nums">{report?.summary.suspectedGroups ?? '—'}</p>
        <p class="mt-0.5 truncate text-sm text-ink-secondary">Possible excess <span class="num">{formatCurrency(report?.summary.suspectedExcess ?? 0)}</span></p>
      </button>
    </div>

    <div class="mb-3 flex flex-wrap items-center gap-2">
      {#if tab === 'exact'}
        <button type="button" class="btn-crimson" on:click={fixExact} disabled={busy || !report || report.summary.exactGroups === 0}>
          {busy ? 'Fixing…' : 'Remove all exact duplicates'}
        </button>
        <span class="text-xs text-ink-muted">Keeps the first credit of every reference.</span>
      {:else}
        <button type="button" class="btn-crimson" on:click={voidSelected} disabled={busy || selected.size === 0}>
          {busy ? 'Voiding…' : `Void selected (${selected.size})`}
        </button>
        {#if selected.size > 0}<span class="text-xs text-ink-muted">{formatCurrency(selectedTotal)} selected</span>{/if}
      {/if}
    </div>

    {#if loading && !report}
      <div class="card p-10 text-center text-sm text-ink-muted">Scanning the ledger…</div>
    {:else if groups.length === 0}
      <div class="card p-10 text-center">
        <p class="text-base font-medium text-ink-primary">No {tab === 'exact' ? 'exact duplicates' : 'suspected twins'} found</p>
        <p class="mt-1 text-sm text-ink-muted">The ledger is clean for your scope.</p>
      </div>
    {:else}
      <div class="space-y-3">
        {#each groups as g (g.keep.id)}
          <div class="card overflow-hidden">
            <div class="flex flex-wrap items-center justify-between gap-2 border-b border-edge px-4 py-3">
              <div class="min-w-0">
                <p class="truncate font-medium text-ink-primary" title={g.customerName}>{g.customerName}</p>
                <p class="truncate text-xs text-ink-muted">
                  {g.imei ? `IMEI ${g.imei} · ` : ''}{g.kind === 'exact' ? `Ref ${cleanRef(g.keep.reference)}` : `${methodLabel(g.keep.method)} by ${g.keep.recordedByName ?? g.keep.recordedBy}`}
                </p>
              </div>
              <div class="flex shrink-0 flex-wrap items-center gap-2">
                <span class="{g.kind === 'exact' ? 'chip-crimson' : 'chip-amber'} tabular-nums">+{formatCurrency(g.excessAmount)} extra</span>
                {#if g.kind === 'suspected'}
                  <button type="button" class="btn-ghost btn-sm" on:click={() => toggleGroup(g)}>
                    {g.extras.every((e) => selected.has(e.id)) ? 'Unselect' : 'Select extras'}
                  </button>
                {/if}
              </div>
            </div>
            <ul class="divide-y divide-edge text-sm">
              <li class="flex items-center gap-2 px-3 py-2.5 sm:gap-3 sm:px-4">
                <span class="w-4 shrink-0"></span>
                <span class="chip-emerald shrink-0">Keep</span>
                <span class="min-w-0 flex-1 truncate text-ink-secondary">{formatDateTime(g.keep.createdAtMillis)}</span>
                <span class="num shrink-0 font-semibold text-ink-primary">{formatCurrency(g.keep.amount)}</span>
              </li>
              {#each g.extras as e (e.id)}
                <li class="flex items-center gap-2 px-3 py-2.5 sm:gap-3 sm:px-4 {selected.has(e.id) ? 'bg-crimson/5' : ''}">
                  {#if g.kind === 'suspected'}
                    <input type="checkbox" class="h-4 w-4 shrink-0" checked={selected.has(e.id)} on:change={() => toggle(e.id)} aria-label="Select duplicate" />
                  {:else}
                    <span class="w-4 shrink-0"></span>
                  {/if}
                  <span class="{g.kind === 'exact' ? 'chip-crimson' : 'chip-amber'} shrink-0">Duplicate</span>
                  <span class="min-w-0 flex-1 truncate text-ink-secondary">
                    {formatDateTime(e.createdAtMillis)} <span class="text-ink-muted">· {gap(g.keep.createdAtMillis, e.createdAtMillis)}</span>
                  </span>
                  <span class="num shrink-0 font-semibold text-crimson">{formatCurrency(e.amount)}</span>
                </li>
              {/each}
            </ul>
          </div>
        {/each}
      </div>
    {/if}
  {/if}
</div>
