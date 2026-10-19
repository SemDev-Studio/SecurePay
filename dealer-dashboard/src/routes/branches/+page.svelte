<script lang="ts">
  import { onMount } from 'svelte';
  import { apiClient, updateBranch, deleteBranch } from '$lib/api/client';
  import Card from '$lib/components/ui/Card.svelte';
  import Badge from '$lib/components/ui/Badge.svelte';
  import PageHeader from '$lib/components/ui/PageHeader.svelte';
  import TopBar from '$lib/components/layout/TopBar.svelte';
  import Modal from '$lib/components/ui/Modal.svelte';
  import { dealer } from '$lib/stores/auth';

  interface Branch {
    id: string;
    name: string;
    agencyId: string;
    agencyName?: string;
    adminId?: string;
    adminName?: string;
    address?: string;
    phone?: string;
    agentCount: number;
    isActive: boolean;
    createdAt: number;
  }

  interface Agency {
    id: string;
    name: string;
  }

  let branches: Branch[] = [];
  let agencies: Agency[] = [];
  let loading = true;
  let error = '';
  let formError = '';
  let showCreateForm = false;
  let creating = false;
  let searchQuery = '';
  let busyId = '';
  let actionError = '';
  $: canManage = $dealer ? ['SUPER_ADMIN', 'AGENCY_OWNER', 'BRANCH_ADMIN'].includes($dealer.role) : false;
  $: isSuperAdmin = $dealer?.role === 'SUPER_ADMIN';

  // ---- edit modal ----
  let editOpen = false;
  let editBranch: Branch | null = null;
  let editName = '';
  let editAddress = '';
  let editPhone = '';
  let editAgencyId = '';
  let editActive = true;
  let editSaving = false;
  let editError = '';

  let newBranch = {
    name: '',
    address: '',
    phone: '',
    agencyId: ''
  };

  onMount(async () => {
    await Promise.all([fetchBranches(), fetchAgencies()]);
  });

  async function fetchAgencies() {
    try {
      const res = await apiClient('/api/agencies');
      if (res.ok) {
        agencies = (await res.json()).map((a: { id: string; name: string }) => ({ id: a.id, name: a.name }));
        if (!newBranch.agencyId && agencies.length === 1) {
          newBranch.agencyId = agencies[0].id;
        }
      }
    } catch {
      /* dropdown stays empty */
    }
  }

  async function fetchBranches() {
    loading = true;
    error = '';
    try {
      const res = await apiClient('/api/branches');
      if (!res.ok) throw new Error('Failed to fetch branches');
      branches = await res.json();
    } catch (e) {
      error = e instanceof Error ? e.message : 'Unknown error';
    } finally {
      loading = false;
    }
  }

  function openEdit(branch: Branch) {
    editBranch = branch;
    editName = branch.name || '';
    editAddress = branch.address || '';
    editPhone = branch.phone || '';
    editAgencyId = branch.agencyId || '';
    editActive = branch.isActive;
    editError = '';
    editOpen = true;
  }

  async function saveEdit() {
    if (!editBranch) return;
    if (editName.trim().length < 2) { editError = 'Branch name must be at least 2 characters'; return; }
    editSaving = true;
    editError = '';
    try {
      await updateBranch(editBranch.id, {
        name: editName.trim(),
        address: editAddress.trim(),
        phone: editPhone.trim(),
        ...(isSuperAdmin && editAgencyId ? { agencyId: editAgencyId } : {}),
        isActive: editActive
      });
      editOpen = false;
      await fetchBranches();
    } catch (e) {
      editError = e instanceof Error ? e.message : 'Failed to update branch';
    } finally {
      editSaving = false;
    }
  }

  async function removeBranch(branch: Branch) {
    if (!confirm(`Permanently delete ${branch.name}? Only branches with no assigned agents can be deleted — otherwise deactivate instead.`)) return;
    busyId = branch.id;
    actionError = '';
    try {
      await deleteBranch(branch.id);
      await fetchBranches();
    } catch (e) {
      actionError = e instanceof Error ? e.message : 'Failed to delete branch';
    } finally {
      busyId = '';
    }
  }

  function toggleForm() {
    showCreateForm = !showCreateForm;
    formError = '';
    if (!showCreateForm) {
      newBranch = {
        name: '',
        address: '',
        phone: '',
        agencyId: agencies.length === 1 ? agencies[0].id : ''
      };
    }
  }

  async function createBranch() {
    if (!newBranch.name.trim() || !newBranch.agencyId) {
      formError = 'Branch name and agency selection are required.';
      return;
    }

    creating = true;
    formError = '';
    try {
      const res = await apiClient('/api/branches', {
        method: 'POST',
        body: JSON.stringify(newBranch)
      });
      if (!res.ok) {
        const data = await res.json();
        throw new Error(data.error || 'Failed to create branch');
      }
      showCreateForm = false;
      newBranch = {
        name: '',
        address: '',
        phone: '',
        agencyId: agencies.length === 1 ? agencies[0].id : ''
      };
      await fetchBranches();
    } catch (e) {
      formError = e instanceof Error ? e.message : 'Failed to create branch';
    } finally {
      creating = false;
    }
  }

  $: filteredBranches = branches.filter((b) => {
    if (!searchQuery.trim()) return true;
    const q = searchQuery.toLowerCase();
    return (
      b.name.toLowerCase().includes(q) ||
      (b.agencyName && b.agencyName.toLowerCase().includes(q)) ||
      (b.address && b.address.toLowerCase().includes(q)) ||
      (b.phone && b.phone.toLowerCase().includes(q))
    );
  });

  $: totalAgents = branches.reduce((sum, b) => sum + (b.agentCount || 0), 0);
  $: uniqueAgencies = new Set(branches.map((b) => b.agencyId)).size;
</script>

<svelte:head>
  <title>Branches · Touch Base</title>
</svelte:head>

<div class="page">
  <TopBar showSearch={false} />

  <PageHeader title="Branches" subtitle="Manage physical branch locations and operational hubs">
    <svelte:fragment slot="actions">
      <button
        type="button"
        class={showCreateForm ? 'btn-outline' : 'btn-primary'}
        on:click={toggleForm}
      >
        <svg class="h-4 w-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4">
          {#if showCreateForm}
            <path d="M6 18L18 6M6 6l12 12" stroke-linecap="round" />
          {:else}
            <path d="M12 5v14M5 12h14" stroke-linecap="round" />
          {/if}
        </svg>
        {showCreateForm ? 'Close Form' : 'New Branch'}
      </button>
    </svelte:fragment>
  </PageHeader>

  {#if showCreateForm}
    <div class="mb-6 rounded-xl border border-edge bg-surface-200 p-5 sm:p-6">
      <form on:submit|preventDefault={createBranch} class="space-y-5">
        <div class="flex items-start justify-between gap-3 border-b border-edge-subtle pb-3">
          <div class="min-w-0">
            <h3 class="text-base font-semibold text-ink-primary">Create New Branch</h3>
            <p class="text-xs text-ink-muted">Set up a new physical branch location under a registered agency</p>
          </div>
          <button
            type="button"
            class="btn-ghost btn-icon h-8 w-8 text-ink-muted hover:text-ink-primary"
            aria-label="Close form"
            on:click={toggleForm}
          >
            <svg class="h-4 w-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2">
              <path d="M6 18L18 6M6 6l12 12" stroke-linecap="round" />
            </svg>
          </button>
        </div>

        {#if formError}
          <div class="alert-error !py-2.5 !text-xs" role="alert">
            {formError}
          </div>
        {/if}

        <div class="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
          <div>
            <label for="branch-name" class="mb-1.5 block text-xs font-medium text-ink-secondary">
              Branch Name <span class="text-crimson">*</span>
            </label>
            <input
              id="branch-name"
              type="text"
              bind:value={newBranch.name}
              placeholder="e.g., Accra Central"
              required
              class="input w-full text-xs"
            />
          </div>

          <div>
            <label for="branch-agency" class="mb-1.5 block text-xs font-medium text-ink-secondary">
              Agency <span class="text-crimson">*</span>
            </label>
            {#if agencies.length === 0}
              <div class="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-amber/40 bg-amber/10 px-3 py-2 text-xs text-amber">
                <span>No agencies found</span>
                <a href="/agencies" class="font-semibold underline hover:opacity-80">Create →</a>
              </div>
            {:else}
              <select id="branch-agency" bind:value={newBranch.agencyId} required class="input w-full text-xs">
                <option value="" disabled>Select agency…</option>
                {#each agencies as agency (agency.id)}
                  <option value={agency.id}>{agency.name} ({agency.id})</option>
                {/each}
              </select>
            {/if}
          </div>

          <div>
            <label for="branch-address" class="mb-1.5 block text-xs font-medium text-ink-secondary">
              Address
            </label>
            <input
              id="branch-address"
              type="text"
              bind:value={newBranch.address}
              placeholder="Street address or location"
              class="input w-full text-xs"
            />
          </div>

          <div>
            <label for="branch-phone" class="mb-1.5 block text-xs font-medium text-ink-secondary">
              Phone Number
            </label>
            <input
              id="branch-phone"
              type="tel"
              bind:value={newBranch.phone}
              placeholder="+233 XX XXX XXXX"
              class="input w-full text-xs"
            />
          </div>
        </div>

        <div class="flex flex-wrap items-center justify-end gap-2 border-t border-edge-subtle pt-4">
          <button type="button" class="btn-ghost text-xs" on:click={toggleForm}>
            Cancel
          </button>
          <button
            type="submit"
            class="btn-primary text-xs"
            disabled={creating || agencies.length === 0}
          >
            {creating ? 'Creating...' : 'Create Branch'}
          </button>
        </div>
      </form>
    </div>
  {/if}

  {#if error}
    <div class="alert-error mb-4" role="alert">
      {error}
    </div>
  {/if}

  {#if actionError}
    <div class="alert-error mb-4" role="alert">{actionError}</div>
  {/if}

  <!-- Stats Bar & Search -->
  <div class="mb-5 flex flex-col gap-3 sm:mb-6 sm:flex-row sm:items-center sm:justify-between">
    <div class="flex flex-wrap items-center gap-2 text-xs text-ink-secondary">
      <span class="chip">Total branches <strong class="font-semibold tabular-nums text-ink-primary">{branches.length}</strong></span>
      <span class="chip">Agencies <strong class="font-semibold tabular-nums text-ink-primary">{uniqueAgencies}</strong></span>
      <span class="chip">Agents <strong class="font-semibold tabular-nums text-ink-primary">{totalAgents}</strong></span>
    </div>

    {#if branches.length > 0}
      <label class="relative block w-full min-w-0 sm:w-64 sm:shrink-0">
        <span class="sr-only">Search branches</span>
        <svg
          aria-hidden="true"
          class="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-ink-muted"
          fill="none"
          viewBox="0 0 24 24"
          stroke="currentColor"
          stroke-width="2"
        >
          <path stroke-linecap="round" stroke-linejoin="round" d="M21 21l-6-6m2-5a7 7 0 11-14 0 7 7 0 0114 0z" />
        </svg>
        <input
          type="search"
          bind:value={searchQuery}
          placeholder="Search branches…"
          class="input w-full !pl-9"
        />
      </label>
    {/if}
  </div>

  {#if loading}
    <div class="flex items-center justify-center py-16">
      <div class="h-8 w-8 animate-spin rounded-full border-2 border-emerald border-t-transparent" role="status" aria-label="Loading"></div>
    </div>
  {:else if branches.length === 0}
    <Card>
      <div class="flex flex-col items-center justify-center py-14 text-center">
        <div class="mb-4 flex h-14 w-14 items-center justify-center rounded-2xl bg-brand-soft text-brand">
          <svg class="h-7 w-7" fill="none" viewBox="0 0 24 24" stroke="currentColor" stroke-width="1.5">
            <path
              stroke-linecap="round"
              stroke-linejoin="round"
              d="M19 21V5a2 2 0 00-2-2H7a2 2 0 00-2 2v16m14 0h2m-2 0h-5m-9 0H3m2 0h5M9 7h1m-1 4h1m4-4h1m-1 4h1m-5 10v-5a1 1 0 011-1h2a1 1 0 011 1v5m-4 0h4"
            />
          </svg>
        </div>
        <p class="text-base font-semibold text-ink-primary">No branches yet</p>
        <p class="mt-1 max-w-sm text-xs text-ink-muted">
          Create physical branch locations under an agency to organize your agents and operations.
        </p>
        <button type="button" class="btn-primary mt-5" on:click={toggleForm}>
          + Create Branch
        </button>
      </div>
    </Card>
  {:else if filteredBranches.length === 0}
    <Card>
      <div class="break-words py-10 text-center text-xs text-ink-muted">
        No branches match your search query "{searchQuery}".
      </div>
    </Card>
  {:else}
    <div class="grid grid-cols-1 gap-4 sm:gap-5 md:grid-cols-2 xl:grid-cols-3">
      {#each filteredBranches as branch (branch.id)}
        <Card class="h-full">
          <div class="flex h-full flex-col justify-between gap-4">
            <div class="space-y-4">
              <div class="flex items-start justify-between gap-3">
                <div class="flex min-w-0 flex-1 items-center gap-3">
                  <div class="flex h-10 w-10 shrink-0 items-center justify-center rounded-xl bg-emerald/10 text-emerald font-semibold text-sm">
                    <svg class="h-5 w-5" fill="none" viewBox="0 0 24 24" stroke="currentColor" stroke-width="1.8">
                      <path stroke-linecap="round" stroke-linejoin="round" d="M19 21V5a2 2 0 00-2-2H7a2 2 0 00-2 2v16m14 0h2m-2 0h-5m-9 0H3m2 0h5M9 7h1m-1 4h1m4-4h1m-1 4h1m-5 10v-5a1 1 0 011-1h2a1 1 0 011 1v5m-4 0h4" />
                    </svg>
                  </div>
                  <div class="min-w-0 flex-1">
                    <h3 class="truncate text-sm font-semibold leading-tight text-ink-primary" title={branch.name}>{branch.name}</h3>
                    {#if branch.agencyName}
                      <p class="mt-0.5 truncate text-xs text-ink-muted" title={branch.agencyName}>
                        Agency: <span class="text-ink-secondary font-medium">{branch.agencyName}</span>
                      </p>
                    {/if}
                  </div>
                </div>
                {#if branch.isActive}
                  <Badge variant="active">Active</Badge>
                {:else}
                  <Badge variant="locked">Inactive</Badge>
                {/if}
              </div>

              <div class="space-y-2 rounded-lg border border-edge-subtle bg-surface-100 p-3 text-xs text-ink-secondary">
                <div class="flex min-w-0 items-center gap-2">
                  <svg class="h-4 w-4 shrink-0 text-ink-muted" fill="none" viewBox="0 0 24 24" stroke="currentColor" stroke-width="1.8">
                    <path stroke-linecap="round" stroke-linejoin="round" d="M17.657 16.657L13.414 20.9a1.998 1.998 0 01-2.827 0l-4.244-4.243a8 8 0 1111.314 0z" />
                    <path stroke-linecap="round" stroke-linejoin="round" d="M15 11a3 3 0 11-6 0 3 3 0 016 0z" />
                  </svg>
                  <span class="min-w-0 truncate" title={branch.address || ''}>{branch.address || 'No address specified'}</span>
                </div>

                <div class="flex min-w-0 items-center gap-2">
                  <svg class="h-4 w-4 shrink-0 text-ink-muted" fill="none" viewBox="0 0 24 24" stroke="currentColor" stroke-width="1.8">
                    <path stroke-linecap="round" stroke-linejoin="round" d="M3 5a2 2 0 012-2h3.28a1 1 0 01.948.684l1.498 4.493a1 1 0 01-.502 1.21l-2.257 1.13a11.042 11.042 0 005.516 5.516l1.13-2.257a1 1 0 011.21-.502l4.493 1.498a1 1 0 01.684.949V19a2 2 0 01-2 2h-1C9.716 21 3 14.284 3 6V5z" />
                  </svg>
                  <span class="num min-w-0 truncate">{branch.phone || 'No phone number'}</span>
                </div>

                {#if branch.adminName}
                  <div class="flex min-w-0 items-center gap-2">
                    <svg class="h-4 w-4 shrink-0 text-ink-muted" fill="none" viewBox="0 0 24 24" stroke="currentColor" stroke-width="1.8">
                      <path stroke-linecap="round" stroke-linejoin="round" d="M16 7a4 4 0 11-8 0 4 4 0 018 0zM12 14a7 7 0 00-7 7h14a7 7 0 00-7-7z" />
                    </svg>
                    <span class="min-w-0 truncate" title={branch.adminName}>Admin: <strong class="font-medium text-ink-primary">{branch.adminName}</strong></span>
                  </div>
                {/if}
              </div>
            </div>

            <div class="space-y-3">
              <div class="flex items-center justify-between border-t border-edge pt-3.5 text-xs">
                <span class="text-ink-muted">Assigned Agents</span>
                <span class="flex items-center gap-1 font-semibold tabular-nums text-ink-primary">
                  <svg class="h-3.5 w-3.5 text-emerald" fill="none" viewBox="0 0 24 24" stroke="currentColor" stroke-width="2">
                    <path stroke-linecap="round" stroke-linejoin="round" d="M17 20h5v-2a3 3 0 00-5.356-1.857M17 20H7m10 0v-2c0-.656-.126-1.283-.356-1.857M7 20H2v-2a3 3 0 015.356-1.857M7 20v-2c0-.656.126-1.283.356-1.857m0 0a5.002 5.002 0 019.288 0M15 7a3 3 0 11-6 0 3 3 0 016 0zm6 3a2 2 0 11-4 0 2 2 0 014 0zM7 10a2 2 0 11-4 0 2 2 0 014 0z" />
                  </svg>
                  {branch.agentCount}
                </span>
              </div>

              {#if canManage}
                <div class="flex flex-wrap items-center justify-end gap-1.5">
                  <button type="button" class="btn-outline btn-sm" disabled={busyId === branch.id} on:click={() => openEdit(branch)}>Edit</button>
                  {#if branch.agentCount === 0 && (isSuperAdmin || $dealer?.role === 'AGENCY_OWNER')}
                    <button type="button" class="btn-outline btn-sm text-crimson hover:bg-crimson/10" disabled={busyId === branch.id} on:click={() => removeBranch(branch)}>Delete</button>
                  {/if}
                </div>
              {/if}
            </div>
          </div>
        </Card>
      {/each}
    </div>
  {/if}
</div>

<!-- Edit branch modal -->
<Modal open={editOpen} title="Edit Branch" size="sm" on:close={() => (editOpen = false)}>
  {#if editError}
    <div class="mb-3 alert-error !text-xs" role="alert">{editError}</div>
  {/if}
  <div class="space-y-3">
    <div>
      <label class="label mb-1 block" for="eb-name">Branch name</label>
      <input id="eb-name" class="input" bind:value={editName} placeholder="e.g. Accra Central" />
    </div>
    <div>
      <label class="label mb-1 block" for="eb-address">Address</label>
      <input id="eb-address" class="input" bind:value={editAddress} placeholder="Street address or location" />
    </div>
    <div>
      <label class="label mb-1 block" for="eb-phone">Phone</label>
      <input id="eb-phone" type="tel" class="input" bind:value={editPhone} placeholder="+233 XX XXX XXXX" />
    </div>
    {#if isSuperAdmin}
      <div>
        <label class="label mb-1 block" for="eb-agency">Agency</label>
        <select id="eb-agency" class="input" bind:value={editAgencyId}>
          {#each agencies as agency (agency.id)}
            <option value={agency.id}>{agency.name}</option>
          {/each}
        </select>
      </div>
    {/if}
    <label class="flex cursor-pointer items-center gap-2 text-xs font-medium text-ink-primary">
      <input type="checkbox" bind:checked={editActive} class="h-4 w-4" style="accent-color: var(--brand);" />
      Active
    </label>
    <p class="text-2xs text-ink-muted">Deactivating hides the branch from pickers but keeps history. Branches with agents cannot be deleted.</p>
  </div>
  <svelte:fragment slot="footer">
    <button type="button" class="btn-outline" on:click={() => (editOpen = false)} disabled={editSaving}>Cancel</button>
    <button type="button" class="btn-primary" on:click={saveEdit} disabled={editSaving}>
      {editSaving ? 'Saving…' : 'Save changes'}
    </button>
  </svelte:fragment>
</Modal>
