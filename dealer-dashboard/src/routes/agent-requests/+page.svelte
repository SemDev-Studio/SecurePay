<script lang="ts">
  import { onMount } from 'svelte';
  import { apiClient } from '$lib/api/client';
  import PageHeader from '$lib/components/ui/PageHeader.svelte';
  import TopBar from '$lib/components/layout/TopBar.svelte';

  type ReqStatus = 'PENDING' | 'APPROVED' | 'REJECTED';

  interface AgentRequest {
    id: string;
    fullName: string;
    email: string;
    phone: string;
    status: ReqStatus;
    requestedBranchId?: string;
    branchName?: string;
    createdAt: number;
  }

  interface Branch {
    id: string;
    name: string;
    agencyName?: string;
  }

  let requests: AgentRequest[] = [];
  let branches: Branch[] = [];
  // requestId -> branch chosen in the row picker (server requires a branch).
  let assignBranch: Record<string, string> = {};
  let loading = true;
  let error = '';
  let processing = '';
  let activeTab: ReqStatus | 'ALL' = 'PENDING';
  let pendingCount = 0;
  let approvedCount = 0;
  let rejectedCount = 0;

  onMount(async () => {
    await Promise.all([fetchRequests(), fetchBranches()]);
  });

  async function fetchBranches() {
    try {
      const res = await apiClient('/api/branches');
      if (res.ok) branches = await res.json();
    } catch { /* picker stays empty; approve shows server error */ }
    applyBranchDefaults();
  }

  function applyBranchDefaults() {
    const next = { ...assignBranch };
    for (const req of requests) {
      if (req.status !== 'PENDING') continue;
      const wanted = req.requestedBranchId || '';
      next[req.id] = wanted && branches.some(b => b.id === wanted)
        ? wanted
        : (next[req.id] && branches.some(b => b.id === next[req.id]) ? next[req.id] : (branches[0]?.id ?? ''));
    }
    assignBranch = next;
  }

  async function fetchRequests() {
    loading = true;
    error = '';
    try {
      // Single fetch for all statuses — counts and tab filtering are derived client-side
      // to avoid extra round-trips and scope mismatch where the 3 count requests
      // could return stale/empty results while the main list succeeds.
      const res = await apiClient('/api/agent-requests');
      if (!res.ok) throw new Error('Failed to fetch requests');
      const all: AgentRequest[] = await res.json();
      pendingCount = all.filter(r => r.status === 'PENDING').length;
      approvedCount = all.filter(r => r.status === 'APPROVED').length;
      rejectedCount = all.filter(r => r.status === 'REJECTED').length;
      requests = activeTab === 'ALL' ? all : all.filter(r => r.status === activeTab);
      applyBranchDefaults();
    } catch (e) {
      error = e instanceof Error ? e.message : 'Unknown error';
    } finally {
      loading = false;
    }
  }

  async function approveRequest(requestId: string) {
    processing = requestId;
    try {
      const res = await apiClient('/api/auth/approve-agent', {
        method: 'POST',
        body: JSON.stringify({ requestId, branchId: assignBranch[requestId] || '' })
      });
      if (!res.ok) {
        const data = await res.json();
        throw new Error(data.error || 'Failed to approve');
      }
      await fetchRequests();
    } catch (e) {
      alert(e instanceof Error ? e.message : 'Failed to approve agent');
    } finally {
      processing = '';
    }
  }

  async function rejectRequest(requestId: string) {
    if (!confirm('Reject this agent request? This cannot be undone.')) return;
    processing = requestId;
    try {
      const res = await apiClient('/api/auth/reject-agent', {
        method: 'POST',
        body: JSON.stringify({ requestId })
      });
      if (!res.ok) {
        const data = await res.json();
        throw new Error(data.error || 'Failed to reject');
      }
      await fetchRequests();
    } catch (e) {
      alert(e instanceof Error ? e.message : 'Failed to reject agent');
    } finally {
      processing = '';
    }
  }

  function formatDate(ts: number): string {
    const ms = ts < 1e11 ? ts * 1000 : ts;
    return new Date(ms).toLocaleDateString('en-GB', {
      year: 'numeric', month: 'short', day: 'numeric', hour: '2-digit', minute: '2-digit'
    });
  }

  function initials(name: string): string {
    return name.split(' ').map(n => n[0]).join('').slice(0, 2).toUpperCase();
  }

  function statusBadgeClass(status: ReqStatus): string {
    if (status === 'PENDING') return 'bg-amber/10 text-amber border border-amber/20';
    if (status === 'APPROVED') return 'bg-emerald/10 text-emerald border border-emerald/20';
    return 'bg-crimson/10 text-crimson border border-crimson/20';
  }

  const tabs: { id: ReqStatus | 'ALL'; label: string; count: () => number }[] = [
    { id: 'PENDING', label: 'Pending', count: () => pendingCount },
    { id: 'APPROVED', label: 'Approved', count: () => approvedCount },
    { id: 'REJECTED', label: 'Rejected', count: () => rejectedCount },
    { id: 'ALL', label: 'All', count: () => pendingCount + approvedCount + rejectedCount },
  ];

  $: if (activeTab) { /* no-op reactive trigger */ }
</script>

<svelte:head>
  <title>Agent Requests · Touch Base</title>
</svelte:head>

<div class="page">
  <TopBar showSearch={false} />

  <PageHeader title="Agent Requests" subtitle="Review and manage agent sign-ups">
    <svelte:fragment slot="actions">
      <button type="button" class="btn-outline" on:click={fetchRequests} disabled={loading}>
        <svg class="h-4 w-4 {loading ? 'animate-spin' : ''}" aria-hidden="true" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2">
          <path d="M4 4v6h6M20 20v-6h-6M4 10a8 8 0 0114-3m2 7a8 8 0 01-14 3" stroke-linecap="round" stroke-linejoin="round"/>
        </svg>
        Refresh
      </button>
    </svelte:fragment>
  </PageHeader>

  <!-- Tabs -->
  <div class="card mb-4 overflow-hidden">
    <div class="flex overflow-x-auto border-b border-edge scrollbar-none" role="tablist" aria-label="Request status">
      {#each tabs as tab (tab.id)}
        <button
          type="button"
          role="tab"
          aria-selected={activeTab === tab.id}
          class="relative shrink-0 px-4 py-3 text-sm font-medium transition-colors whitespace-nowrap
                 {activeTab === tab.id ? 'text-emerald' : 'text-ink-secondary hover:text-ink-primary'}"
          on:click={() => { activeTab = tab.id; fetchRequests(); }}
        >
          {tab.label}
          <span class="ml-2 inline-flex items-center justify-center rounded-md bg-surface-100 px-1.5 py-0.5 text-xs font-medium text-ink-muted tabular-nums">
            {tab.count()}
          </span>
          {#if activeTab === tab.id}
            <span class="absolute inset-x-0 bottom-0 h-0.5 bg-emerald" aria-hidden="true"></span>
          {/if}
        </button>
      {/each}
    </div>

    {#if loading}
      <div class="divide-y divide-edge" aria-busy="true" aria-label="Loading requests">
        {#each [0, 1, 2] as i (i)}
          <div class="flex items-center gap-3 px-4 py-4">
            <div class="skeleton h-9 w-9 rounded-lg"></div>
            <div class="flex-1 space-y-2"><div class="skeleton h-3.5 w-1/3"></div><div class="skeleton h-3 w-1/4"></div></div>
          </div>
        {/each}
      </div>
    {:else if error}
      <div class="m-4 alert-error" role="alert">{error}</div>
    {:else if requests.length === 0}
      <div class="flex flex-col items-center justify-center px-4 py-16 text-center">
        <svg aria-hidden="true" class="mb-3 h-12 w-12 text-ink-muted" fill="none" viewBox="0 0 24 24" stroke="currentColor" stroke-width="1.5">
          <path stroke-linecap="round" stroke-linejoin="round" d="M9 12l2 2 4-4m5.618-4.016A11.955 11.955 0 0112 2.944a11.955 11.955 0 01-8.618 3.04A12.02 12.02 0 003 9c0 5.591 3.824 10.29 9 11.622 5.176-1.332 9-6.03 9-11.622 0-1.042-.133-2.052-.382-3.016z" />
        </svg>
        <p class="text-sm font-medium text-ink-primary">No {activeTab === 'ALL' ? '' : activeTab.toLowerCase()} requests</p>
        <p class="mt-1 text-xs text-ink-muted">
          {activeTab === 'PENDING' ? 'All caught up — no pending sign-ups.' : 'Nothing to show here yet.'}
        </p>
      </div>
    {:else}
      <div class="table-wrap">
        <table class="data-table min-w-[860px]">
          <thead>
            <tr>
              <th>Agent</th>
              <th>Contact</th>
              <th>Branch</th>
              <th>Submitted</th>
              <th>Status</th>
              <th class="text-right">Actions</th>
            </tr>
          </thead>
          <tbody>
            {#each requests as req (req.id)}
              <tr class="transition-colors hover:bg-hover">
                <td>
                  <div class="flex max-w-[15rem] items-center gap-3">
                    <span class="flex h-9 w-9 shrink-0 items-center justify-center rounded-lg text-xs font-semibold text-white" style="background-color: var(--brand);">
                      {initials(req.fullName || 'A')}
                    </span>
                    <div class="min-w-0">
                      <p class="truncate text-sm font-medium text-ink-primary" title={req.fullName}>{req.fullName}</p>
                    </div>
                  </div>
                </td>
                <td>
                  <div class="max-w-[15rem]">
                    <p class="truncate text-sm text-ink-primary" title={req.email}>{req.email}</p>
                    <p class="num text-xs text-ink-muted">{req.phone}</p>
                  </div>
                </td>
                <td class="text-sm text-ink-secondary"><span class="block max-w-[12rem] truncate" title={req.branchName || ''}>{req.branchName || '—'}</span></td>
                <td class="text-xs text-ink-muted whitespace-nowrap">{formatDate(req.createdAt)}</td>
                <td>
                  <span class="inline-flex items-center whitespace-nowrap rounded-md px-2 py-0.5 text-xs font-medium {statusBadgeClass(req.status)}">
                    {req.status.charAt(0) + req.status.slice(1).toLowerCase()}
                  </span>
                </td>
                <td class="text-right">
                  {#if req.status === 'PENDING'}
                    <div class="flex flex-nowrap items-center justify-end gap-2">
                      {#if branches.length === 0}
                        <span class="whitespace-nowrap text-xs text-amber">Create a branch first</span>
                      {:else}
                        <select
                          class="input !w-auto max-w-[12rem] !py-1.5 !px-2 text-xs"
                          aria-label="Branch to assign"
                          bind:value={assignBranch[req.id]}
                          title="Branch to assign this agent to"
                        >
                          {#each branches as b (b.id)}
                            <option value={b.id}>{b.name}{b.agencyName ? ` — ${b.agencyName}` : ''}</option>
                          {/each}
                        </select>
                      {/if}
                      <button
                        type="button"
                        class="btn-primary btn-sm"
                        disabled={processing === req.id || branches.length === 0 || !assignBranch[req.id]}
                        on:click={() => approveRequest(req.id)}
                      >
                        {#if processing === req.id}
                          <span class="h-3.5 w-3.5 animate-spin rounded-full border-2 border-white border-t-transparent" aria-label="Processing"></span>
                        {:else}Approve{/if}
                      </button>
                      <button
                        type="button"
                        class="btn-outline btn-sm text-crimson hover:border-crimson/30 hover:bg-crimson/10"
                        disabled={processing === req.id}
                        on:click={() => rejectRequest(req.id)}
                      >Reject</button>
                    </div>
                  {:else}
                    <span class="text-xs text-ink-muted">—</span>
                  {/if}
                </td>
              </tr>
            {/each}
          </tbody>
        </table>
      </div>
    {/if}
  </div>
</div>
