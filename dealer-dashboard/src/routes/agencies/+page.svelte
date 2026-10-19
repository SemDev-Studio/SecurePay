<script lang="ts">
  import { onMount } from 'svelte';
  import { apiClient, updateAgency, deleteAgency } from '$lib/api/client';
  import Card from '$lib/components/ui/Card.svelte';
  import Badge from '$lib/components/ui/Badge.svelte';
  import PageHeader from '$lib/components/ui/PageHeader.svelte';
  import TopBar from '$lib/components/layout/TopBar.svelte';
  import Modal from '$lib/components/ui/Modal.svelte';
  import { dealer } from '$lib/stores/auth';

  interface Agency {
    id: string;
    name: string;
    ownerId: string;
    ownerName?: string;
    phone?: string;
    region?: string;
    branchCount: number;
    agentCount: number;
    isActive: boolean;
    createdAt: number;
  }

  let agencies: Agency[] = [];
  let loading = true;
  let error = '';
  let formError = '';
  let showCreateForm = false;
  let creating = false;
  let busyId = '';
  let actionError = '';
  $: isSuperAdmin = $dealer?.role === 'SUPER_ADMIN';
  $: canEdit = $dealer ? ['SUPER_ADMIN', 'AGENCY_OWNER'].includes($dealer.role) : false;

  // ---- edit modal ----
  let editOpen = false;
  let editAgency: Agency | null = null;
  let editName = '';
  let editPhone = '';
  let editRegion = '';
  let editActive = true;
  let editSaving = false;
  let editError = '';

  let newAgency = {
    name: '',
    phone: '',
    region: ''
  };

  onMount(async () => {
    await fetchAgencies();
  });

  async function fetchAgencies() {
    loading = true;
    error = '';
    try {
      const res = await apiClient('/api/agencies');
      if (!res.ok) throw new Error('Failed to fetch agencies');
      agencies = await res.json();
    } catch (e) {
      error = e instanceof Error ? e.message : 'Unknown error';
    } finally {
      loading = false;
    }
  }

  function openEdit(agency: Agency) {
    editAgency = agency;
    editName = agency.name || '';
    editPhone = agency.phone || '';
    editRegion = agency.region || '';
    editActive = agency.isActive;
    editError = '';
    editOpen = true;
  }

  async function saveEdit() {
    if (!editAgency) return;
    if (editName.trim().length < 2) { editError = 'Agency name must be at least 2 characters'; return; }
    editSaving = true;
    editError = '';
    try {
      await updateAgency(editAgency.id, {
        name: editName.trim(),
        phone: editPhone.trim(),
        region: editRegion.trim(),
        isActive: editActive
      });
      editOpen = false;
      await fetchAgencies();
    } catch (e) {
      editError = e instanceof Error ? e.message : 'Failed to update agency';
    } finally {
      editSaving = false;
    }
  }

  async function removeAgency(agency: Agency) {
    if (!confirm(`Permanently delete ${agency.name}? Only empty agencies (no branches or staff) can be deleted. Otherwise deactivate it instead.`)) return;
    busyId = agency.id;
    actionError = '';
    try {
      await deleteAgency(agency.id);
      await fetchAgencies();
    } catch (e) {
      actionError = e instanceof Error ? e.message : 'Failed to delete agency';
    } finally {
      busyId = '';
    }
  }

  function toggleForm() {
    showCreateForm = !showCreateForm;
    formError = '';
    if (!showCreateForm) {
      newAgency = { name: '', phone: '', region: '' };
    }
  }

  async function createAgency() {
    if (!newAgency.name.trim()) {
      formError = 'Agency name is required.';
      return;
    }

    creating = true;
    formError = '';
    try {
      const res = await apiClient('/api/agencies', {
        method: 'POST',
        body: JSON.stringify(newAgency)
      });
      if (!res.ok) {
        const data = await res.json();
        throw new Error(data.error || 'Failed to create agency');
      }
      showCreateForm = false;
      newAgency = { name: '', phone: '', region: '' };
      await fetchAgencies();
    } catch (e) {
      formError = e instanceof Error ? e.message : 'Failed to create agency';
    } finally {
      creating = false;
    }
  }
</script>

<svelte:head>
  <title>Agencies · Touch Base</title>
</svelte:head>

<div class="page">
  <TopBar showSearch={false} />

  <PageHeader title="Agencies" subtitle="Manage DSL agencies and regional leaders">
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
        {showCreateForm ? 'Close Form' : 'New Agency'}
      </button>
    </svelte:fragment>
  </PageHeader>

  {#if showCreateForm}
    <div class="mb-6 rounded-xl border border-edge bg-surface-200 p-5 sm:p-6">
      <form on:submit|preventDefault={createAgency} class="space-y-5">
        <div class="flex items-start justify-between gap-3 border-b border-edge-subtle pb-3">
          <div class="min-w-0">
            <h3 class="text-base font-semibold text-ink-primary">Create New Agency</h3>
            <p class="text-xs text-ink-muted">Add a regional DSL agency to manage branches and agents</p>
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

        <div class="grid gap-4 sm:grid-cols-3">
          <div>
            <label for="agency-name" class="mb-1.5 block text-xs font-medium text-ink-secondary">
              Agency Name <span class="text-crimson">*</span>
            </label>
            <input
              id="agency-name"
              type="text"
              bind:value={newAgency.name}
              placeholder="e.g., Greater Accra DSL"
              required
              class="input w-full text-xs"
            />
          </div>
          <div>
            <label for="agency-region" class="mb-1.5 block text-xs font-medium text-ink-secondary">
              Region
            </label>
            <input
              id="agency-region"
              type="text"
              bind:value={newAgency.region}
              placeholder="e.g., Greater Accra"
              class="input w-full text-xs"
            />
          </div>
          <div>
            <label for="agency-phone" class="mb-1.5 block text-xs font-medium text-ink-secondary">
              Phone Number
            </label>
            <input
              id="agency-phone"
              type="tel"
              bind:value={newAgency.phone}
              placeholder="+233 XX XXX XXXX"
              class="input w-full text-xs"
            />
          </div>
        </div>

        <div class="flex flex-wrap items-center justify-end gap-2 border-t border-edge-subtle pt-4">
          <button type="button" class="btn-ghost text-xs" on:click={toggleForm}>
            Cancel
          </button>
          <button type="submit" class="btn-primary text-xs" disabled={creating}>
            {creating ? 'Creating...' : 'Create Agency'}
          </button>
        </div>
      </form>
    </div>
  {/if}

  {#if loading}
    <div class="flex items-center justify-center py-16">
      <div class="h-8 w-8 animate-spin rounded-full border-2 border-emerald border-t-transparent" role="status" aria-label="Loading"></div>
    </div>
  {:else if error}
    <div class="alert-error" role="alert">
      {error}
    </div>
  {:else if agencies.length === 0}
    <Card>
      <div class="flex flex-col items-center justify-center py-14 text-center">
        <div class="mb-4 flex h-14 w-14 items-center justify-center rounded-2xl bg-brand-soft text-brand">
          <svg class="h-7 w-7" fill="none" viewBox="0 0 24 24" stroke="currentColor" stroke-width="1.5">
            <path stroke-linecap="round" stroke-linejoin="round" d="M8 14v3m4-3v3m4-3v3M3 21h18M3 10h18M3 7l9-4 9 4M4 10h16v11H4V10z" />
          </svg>
        </div>
        <p class="text-base font-semibold text-ink-primary">No agencies yet</p>
        <p class="mt-1 max-w-sm text-xs text-ink-muted">
          Create your first agency to organize branches and regional teams.
        </p>
        <button type="button" class="btn-primary mt-5" on:click={toggleForm}>
          + Create Agency
        </button>
      </div>
    </Card>
  {:else}
    {#if actionError}
      <div class="alert-error mb-4" role="alert">{actionError}</div>
    {/if}
    <div class="grid grid-cols-1 gap-4 sm:gap-5 md:grid-cols-2 xl:grid-cols-3">
      {#each agencies as agency (agency.id)}
        <Card class="h-full">
          <div class="flex h-full flex-col justify-between gap-4">
            <div class="space-y-4">
              <div class="flex items-start justify-between gap-3">
                <div class="flex min-w-0 flex-1 items-center gap-3">
                  <div class="flex h-10 w-10 shrink-0 items-center justify-center rounded-xl bg-brand-soft text-brand font-semibold text-sm">
                    {(agency.name || 'A').slice(0, 2).toUpperCase()}
                  </div>
                  <div class="min-w-0 flex-1">
                    <h3 class="truncate text-sm font-semibold leading-tight text-ink-primary" title={agency.name}>{agency.name}</h3>
                    {#if agency.ownerName}
                      <p class="mt-0.5 truncate text-xs text-ink-muted" title={agency.ownerName}>
                        Owner: <span class="text-ink-secondary font-medium">{agency.ownerName}</span>
                      </p>
                    {/if}
                  </div>
                </div>
                {#if agency.isActive}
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
                  <span class="min-w-0 truncate" title={agency.region || 'Not specified'}>Region: <strong class="font-medium text-ink-primary">{agency.region || 'Not specified'}</strong></span>
                </div>

                <div class="flex min-w-0 items-center gap-2">
                  <svg class="h-4 w-4 shrink-0 text-ink-muted" fill="none" viewBox="0 0 24 24" stroke="currentColor" stroke-width="1.8">
                    <path stroke-linecap="round" stroke-linejoin="round" d="M3 5a2 2 0 012-2h3.28a1 1 0 01.948.684l1.498 4.493a1 1 0 01-.502 1.21l-2.257 1.13a11.042 11.042 0 005.516 5.516l1.13-2.257a1 1 0 011.21-.502l4.493 1.498a1 1 0 01.684.949V19a2 2 0 01-2 2h-1C9.716 21 3 14.284 3 6V5z" />
                  </svg>
                  <span class="num min-w-0 truncate">{agency.phone || 'No phone number'}</span>
                </div>
              </div>
            </div>

            <div class="space-y-3">
              <div class="flex flex-wrap items-center justify-between gap-x-4 gap-y-2 border-t border-edge pt-3.5 text-xs">
                <div class="flex items-center gap-1.5 text-ink-muted">
                  <svg class="h-3.5 w-3.5 text-ink-muted" fill="none" viewBox="0 0 24 24" stroke="currentColor" stroke-width="2">
                    <path stroke-linecap="round" stroke-linejoin="round" d="M19 21V5a2 2 0 00-2-2H7a2 2 0 00-2 2v16m14 0h2m-2 0h-5m-9 0H3m2 0h5" />
                  </svg>
                  <span>Branches:</span>
                  <span class="font-semibold tabular-nums text-ink-primary">{agency.branchCount}</span>
                </div>
                <div class="flex items-center gap-1.5 text-ink-muted">
                  <svg class="h-3.5 w-3.5 text-emerald" fill="none" viewBox="0 0 24 24" stroke="currentColor" stroke-width="2">
                    <path stroke-linecap="round" stroke-linejoin="round" d="M17 20h5v-2a3 3 0 00-5.356-1.857M17 20H7m10 0v-2c0-.656-.126-1.283-.356-1.857M7 20H2v-2a3 3 0 015.356-1.857M7 20v-2c0-.656.126-1.283.356-1.857m0 0a5.002 5.002 0 019.288 0M15 7a3 3 0 11-6 0 3 3 0 016 0zm6 3a2 2 0 11-4 0 2 2 0 014 0zM7 10a2 2 0 11-4 0 2 2 0 014 0z" />
                  </svg>
                  <span>Agents:</span>
                  <span class="font-semibold tabular-nums text-ink-primary">{agency.agentCount}</span>
                </div>
              </div>

              {#if canEdit}
                <div class="flex flex-wrap items-center justify-end gap-1.5">
                  <button type="button" class="btn-outline btn-sm" disabled={busyId === agency.id} on:click={() => openEdit(agency)}>Edit</button>
                  {#if isSuperAdmin && agency.branchCount === 0 && agency.agentCount === 0}
                    <button type="button" class="btn-outline btn-sm text-crimson hover:bg-crimson/10" disabled={busyId === agency.id} on:click={() => removeAgency(agency)}>Delete</button>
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

<!-- Edit agency modal -->
<Modal open={editOpen} title="Edit Agency" size="sm" on:close={() => (editOpen = false)}>
  {#if editError}
    <div class="alert-error mb-3 !px-3 !py-2 !text-xs" role="alert">{editError}</div>
  {/if}
  <div class="space-y-3">
    <div>
      <label class="label mb-1 block" for="ea-name">Agency name</label>
      <input id="ea-name" class="input" bind:value={editName} placeholder="e.g. DSL Agencies" />
    </div>
    <div>
      <label class="label mb-1 block" for="ea-region">Region</label>
      <input id="ea-region" class="input" bind:value={editRegion} placeholder="e.g. Greater Accra" />
    </div>
    <div>
      <label class="label mb-1 block" for="ea-phone">Phone</label>
      <input id="ea-phone" type="tel" class="input" bind:value={editPhone} placeholder="+233 XX XXX XXXX" />
    </div>
    <label class="flex cursor-pointer items-center gap-2 text-xs font-medium text-ink-primary">
      <input type="checkbox" bind:checked={editActive} class="h-4 w-4" style="accent-color: var(--brand);" />
      Active (visible across the dashboard)
    </label>
    <p class="text-2xs text-ink-muted">Deactivating hides the agency from pickers but keeps all history. Only Super Admin can delete empty agencies.</p>
  </div>
  <svelte:fragment slot="footer">
    <button type="button" class="btn-outline" on:click={() => (editOpen = false)} disabled={editSaving}>Cancel</button>
    <button type="button" class="btn-primary" on:click={saveEdit} disabled={editSaving}>
      {editSaving ? 'Saving…' : 'Save changes'}
    </button>
  </svelte:fragment>
</Modal>
