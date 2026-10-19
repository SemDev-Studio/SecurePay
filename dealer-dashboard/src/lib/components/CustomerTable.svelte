<script lang="ts">
  import { onDestroy, onMount } from 'svelte';
  import type { Customer, Status } from '$lib/types';
  import { customers, deleteCustomer, extendTimer, reduceTimer, forceRemoteLock, pending } from '$lib/stores/customers';
  import { dealer } from '$lib/stores/auth';
  import { formatCountdown, formatCurrency, formatPhone } from '$lib/utils/format';
  import StatusBadge from '$lib/components/ui/StatusBadge.svelte';

  export let extendHours = 24;
  export let statusFilter: Status | 'ALL' = 'ALL';
  export let search: string = '';
  export let onSelect: (id: string) => void = () => {};

  let now: number = Date.now();
  let interval: ReturnType<typeof setInterval> | undefined;

  onMount(() => {
    interval = setInterval(() => {
      now = Date.now();
    }, 1000);
  });

  onDestroy(() => {
    if (interval) {
      clearInterval(interval);
    }
  });

  function remainingMs(customer: Customer): number {
    return customer.nextPaymentDueEpochMillis - now;
  }

  function isPending(set: Set<string>, id: string): boolean {
    return set.has(id);
  }

  function paidRatio(customer: Customer): number {
    if (customer.totalLoanAmount === 0) return 0;
    return (customer.amountPaid / customer.totalLoanAmount) * 100;
  }

  async function onExtend(id: string): Promise<void> {
    await extendTimer(id, extendHours);
  }

  async function onReduce(id: string): Promise<void> {
    await reduceTimer(id, extendHours);
  }

  async function onLock(id: string): Promise<void> {
    await forceRemoteLock(id);
  }

  async function onDelete(customer: Customer): Promise<void> {
    const ok = window.confirm(
      `Delete ${customer.customerName}? This removes the account, payments, lock events, provisioning tokens, and returns the device to in-stock.`
    );
    if (!ok) return;
    await deleteCustomer(customer.id);
  }

  function initials(name: string): string {
    return (name || '?').split(' ').filter(Boolean).map((p) => p[0]).join('').slice(0, 2).toUpperCase();
  }

  function progressGradient(ratio: number): string {
    const from = ratio > 80 ? '#10B981' : ratio > 50 ? '#F59E0B' : '#EF4444';
    const to = ratio > 80 ? '#34D399' : ratio > 50 ? '#FBBF24' : '#F87171';
    return `linear-gradient(90deg, ${from}, ${to})`;
  }

  function onRowKey(e: KeyboardEvent, id: string): void {
    if (e.key === 'Enter' || e.key === ' ') {
      e.preventDefault();
      onSelect(id);
    }
  }

  function avatarHue(id: string): number {
    const digits = id.replace(/\D/g, '');
    const seed = Number.parseInt(digits || '17', 10);
    return (seed * 37) % 360;
  }

  // Agents can never delete customers — branch admins and above only.
  $: canDeleteCustomers = $dealer ? $dealer.role !== 'AGENT' : false;

  $: visible = $customers.filter((c) => {
    const matchesStatus = statusFilter === 'ALL' || c.status === statusFilter;
    const q = search.trim().toLowerCase();
    if (!q) return matchesStatus;
    const haystack = `${c.customerName} ${c.phoneNumber} ${c.imei} ${c.deviceModel} ${c.id}`.toLowerCase();
    return matchesStatus && haystack.includes(q);
  });
</script>

<div class="card overflow-hidden">
  {#if visible.length === 0}
    <div class="empty-state">
      <span class="empty-state-icon">
        <svg class="h-5 w-5" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" aria-hidden="true">
          <path d="M21 21l-4.3-4.3M11 18a7 7 0 110-14 7 7 0 010 14z" stroke-linecap="round" />
        </svg>
      </span>
      <p class="text-sm text-ink-secondary">No accounts match your filters.</p>
      <p class="text-2xs text-ink-muted">Try a different status or search term.</p>
    </div>
  {:else}
    <!-- Mobile / small tablet: stacked cards instead of a 980px-wide table. -->
    <ul class="divide-y divide-edge md:hidden">
      {#each visible as customer (customer.id)}
        {@const ratio = paidRatio(customer)}
        {@const left = remainingMs(customer)}
        {@const busy = isPending($pending, customer.id)}
        <li class="min-w-0 p-4">
          <div
            class="flex min-w-0 cursor-pointer items-start gap-3 rounded-lg focus:outline-none focus-visible:ring-2 focus-visible:ring-[color:var(--brand)]"
            role="button"
            tabindex="0"
            aria-label="Open {customer.customerName}"
            on:click={() => onSelect(customer.id)}
            on:keydown={(e) => onRowKey(e, customer.id)}
          >
            <span
              class="flex h-10 w-10 shrink-0 items-center justify-center rounded-full text-xs font-semibold text-white"
              style="background: linear-gradient(135deg, hsl({avatarHue(customer.id)}, 70%, 60%), hsl({(avatarHue(customer.id) + 40) % 360}, 70%, 50%));"
              aria-hidden="true"
            >
              {initials(customer.customerName)}
            </span>
            <div class="min-w-0 flex-1">
              <div class="flex min-w-0 items-start justify-between gap-2">
                <p class="min-w-0 truncate font-medium text-ink-primary" title={customer.customerName}>{customer.customerName}</p>
                <StatusBadge status={customer.status} size="sm" />
              </div>
              <p class="truncate text-2xs text-ink-muted" title="{customer.deviceModel} · {customer.imei}">
                {customer.deviceModel} · <span class="font-mono">{customer.imei}</span>
              </p>
              <p class="truncate text-2xs text-ink-muted">{formatPhone(customer.phoneNumber)}</p>
            </div>
          </div>

          <div class="mt-3 grid grid-cols-2 gap-3 text-2xs">
            <div class="min-w-0">
              <div class="mb-1 flex items-baseline justify-between gap-2 text-ink-secondary">
                <span class="num truncate font-medium text-ink-primary">{formatCurrency(customer.amountPaid)}</span>
                <span class="num shrink-0">{ratio.toFixed(0)}%</span>
              </div>
              <div class="h-1.5 w-full overflow-hidden rounded-full" style="background: var(--progress-track);">
                <div class="h-full rounded-full" style="width: {Math.min(100, ratio)}%; background: {progressGradient(ratio)};"></div>
              </div>
              <p class="num mt-1 truncate text-ink-muted">{formatCurrency(customer.remainingBalance)} left</p>
            </div>
            <div class="min-w-0 text-right">
              <p class="text-ink-muted">Next due</p>
              <p class="num font-mono text-sm {left <= 0 ? 'font-semibold text-crimson' : 'text-ink-primary'}">{formatCountdown(left)}</p>
            </div>
          </div>

          <div class="mt-3 grid grid-cols-3 gap-2 {canDeleteCustomers ? 'min-[400px]:grid-cols-4' : ''}">
            <button type="button" class="btn-emerald btn-sm" disabled={busy} on:click={() => onExtend(customer.id)}>+{extendHours}h</button>
            <button type="button" class="btn-amber btn-sm" disabled={busy} on:click={() => onReduce(customer.id)}>-{extendHours}h</button>
            <button type="button" class="btn-crimson btn-sm" disabled={customer.status === 'LOCKED' || busy} on:click={() => onLock(customer.id)}>Lock</button>
            {#if canDeleteCustomers}
              <button type="button" class="btn-outline btn-sm col-span-3 text-crimson hover:bg-crimson/10 min-[400px]:col-span-1" disabled={busy} on:click={() => onDelete(customer)}>Delete</button>
            {/if}
          </div>
        </li>
      {/each}
    </ul>

    <div class="table-wrap hidden md:block">
      <table class="data-table min-w-[980px]">
        <thead>
          <tr>
            <th>Customer</th>
            <th>Device · Plan</th>
            <th>Loan progress</th>
            <th>Status</th>
            <th>Next due</th>
            <th class="text-right">Actions</th>
          </tr>
        </thead>
        <tbody>
          {#each visible as customer (customer.id)}
            {@const ratio = paidRatio(customer)}
            {@const left = remainingMs(customer)}
            <tr
              class="group cursor-pointer transition-colors hover:bg-hover"
              on:click={() => onSelect(customer.id)}
            >
              <td class="py-3.5">
                <div class="flex max-w-[17rem] items-center gap-3">
                  <span
                    class="flex h-9 w-9 shrink-0 items-center justify-center rounded-full text-xs font-semibold text-white"
                    style="background: linear-gradient(135deg, hsl({avatarHue(customer.id)}, 70%, 60%), hsl({(avatarHue(customer.id) + 40) % 360}, 70%, 50%));"
                    aria-hidden="true"
                  >
                    {initials(customer.customerName)}
                  </span>
                  <div class="min-w-0">
                    <button
                      type="button"
                      class="block max-w-full truncate text-left font-medium text-ink-primary hover:underline focus:outline-none focus-visible:underline"
                      title={customer.customerName}
                      on:click|stopPropagation={() => onSelect(customer.id)}
                    >{customer.customerName}</button>
                    <div class="truncate text-2xs text-ink-muted" title="{customer.id} · {formatPhone(customer.phoneNumber)}">{customer.id} · <span class="num">{formatPhone(customer.phoneNumber)}</span></div>
                  </div>
                </div>
              </td>
              <td class="py-3.5">
                <div class="max-w-[14rem]">
                  <div class="truncate text-ink-primary" title={customer.deviceModel}>{customer.deviceModel}</div>
                  <div class="truncate text-2xs text-ink-muted" title="{customer.planName} · {formatCurrency(customer.dailyRate)}/day">{customer.planName} · <span class="num">{formatCurrency(customer.dailyRate)}/day</span></div>
                </div>
              </td>
              <td class="min-w-[200px] py-3.5">
                <div class="mb-1 flex items-baseline justify-between gap-2 text-2xs text-ink-secondary">
                  <span class="num font-medium text-ink-primary">{formatCurrency(customer.amountPaid)}</span>
                  <span class="num">{ratio.toFixed(0)}%</span>
                </div>
                <div class="h-1.5 w-full overflow-hidden rounded-full" style="background: var(--progress-track);">
                  <div
                    class="h-full rounded-full"
                    style="width: {Math.min(100, ratio)}%; background: {progressGradient(ratio)};"
                  ></div>
                </div>
                <div class="num mt-1 text-2xs text-ink-muted">
                  {formatCurrency(customer.remainingBalance)} left
                </div>
              </td>
              <td class="py-3.5">
                <StatusBadge status={customer.status} size="sm" />
              </td>
              <td class="py-3.5">
                <span
                  class="num font-mono text-sm {left <= 0 ? 'font-semibold text-crimson' : 'text-ink-primary'}"
                >
                  {formatCountdown(left)}
                </span>
              </td>
              <td class="py-3.5">
                <div class="flex flex-nowrap justify-end gap-1.5 opacity-90 transition-opacity group-hover:opacity-100">
                  <button
                    type="button"
                    class="btn-emerald btn-sm"
                    disabled={isPending($pending, customer.id)}
                    on:click|stopPropagation={() => onExtend(customer.id)}
                    title="Extend timer by {extendHours} hours"
                  >
                    +{extendHours}h
                  </button>
                  <button
                    type="button"
                    class="btn-amber btn-sm"
                    disabled={isPending($pending, customer.id)}
                    on:click|stopPropagation={() => onReduce(customer.id)}
                    title="Reduce timer by {extendHours} hours"
                  >
                    -{extendHours}h
                  </button>
                  <button
                    type="button"
                    class="btn-crimson btn-sm"
                    disabled={customer.status === 'LOCKED' || isPending($pending, customer.id)}
                    on:click|stopPropagation={() => onLock(customer.id)}
                  >
                    Lock
                  </button>
                  {#if canDeleteCustomers}
                    <button
                      type="button"
                      class="btn-outline btn-sm text-crimson hover:bg-crimson/10"
                      disabled={isPending($pending, customer.id)}
                      on:click|stopPropagation={() => onDelete(customer)}
                    >
                      Delete
                    </button>
                  {/if}
                </div>
              </td>
            </tr>
          {/each}
        </tbody>
      </table>
    </div>
  {/if}
</div>
