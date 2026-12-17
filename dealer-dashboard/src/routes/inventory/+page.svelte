<script lang="ts">
  import PageHeader from '$lib/components/ui/PageHeader.svelte';
  import TopBar from '$lib/components/layout/TopBar.svelte';
  import StatusBadge from '$lib/components/ui/StatusBadge.svelte';
  import Donut from '$lib/components/charts/Donut.svelte';
  import { customers } from '$lib/stores/customers';
  import { portfolioMetrics } from '$lib/stores/portfolio';
  import { formatCurrency, formatDate } from '$lib/utils/format';
  import { deleteDevice, getSecurityPolicy, listDevices, updateSecurityPolicy, type InventoryDevice, listProductModels, createProductModel, updateProductModel, deleteProductModel, assignDevice, type ProductModel, grantEmergencyRelease, listEmergencyReleases, revokeEmergencyRelease, pushCustomerUpdate, type EmergencyReleaseGrantView } from '$lib/api/client';
  import { openAddDevice, openNewLoan, openProvision } from '$lib/stores/ui';
  import { dealer } from '$lib/stores/auth';
  import { onMount } from 'svelte';

  type DeviceRow = InventoryDevice;

  let view: 'cards' | 'table' = 'table';

  // Agents can register devices but can never delete them (admin-only).
  $: canDeleteDevices = $dealer ? $dealer.role !== 'AGENT' : false;
  $: isAdmin = $dealer ? $dealer.role !== 'AGENT' : false;
  $: isAgentView = $dealer?.role === 'AGENT';

  function regLocationUrl(device: DeviceRow): string | null {
    return device.registrationLat != null && device.registrationLng != null
      ? `https://www.google.com/maps?q=${device.registrationLat},${device.registrationLng}`
      : null;
  }
  let devices: DeviceRow[] = [];
  let devicesLoading = false;
  let inventoryError: string | null = null;
  let emergencyGrants: EmergencyReleaseGrantView[] = [];
  let manualEmergencyImei = '';
  let manualEmergencyReason = 'Accidental account deletion';
  let manualEmergencyBusy = false;
  let manualEmergencyError: string | null = null;
  let manualEmergencySuccess: string | null = null;
  let pushingUpdate = false;
  let pushUpdateError: string | null = null;
  let pushUpdateSuccess: string | null = null;
  let frpAccountIdsText = '';
  let securityStatus = 'Loading EFRP policy...';
  let securityError: string | null = null;
  let isSavingSecurity = false;

  // Product catalog (admin-owned pricing)
  let productModels: ProductModel[] = [];
  let catalogLoading = false;
  let catalogError: string | null = null;
  let newProd = { name: '', model: '', totalGhs: '', downGhs: '', dailyGhs: '', term: '' };
  let creatingProd = false;

  // Edit product modal state
  let editProdModal = false;
  let editProd = { id: '', name: '', model: '', totalGhs: '', downGhs: '', dailyGhs: '', term: '', isActive: true };
  let editingProd = false;

  // Assignment
  let agents: { id: string; name: string }[] = [];
  let agentsLoading = false;
  let assignBusyId: string | null = null;

  $: m = $portfolioMetrics;
  $: inStockCount = devices.filter(d => d.status === 'in_stock').length;
  $: assignedCount = devices.filter(d => d.assignedTo).length;
  $: emergencyGrantByImei = new Map(emergencyGrants.map(g => [g.imei, g]));

  function initials(name: string) {
    return (name || '?').split(' ').map(p => p[0]).join('').slice(0, 2).toUpperCase();
  }
  function progressColor(ratio: number) {
    if (ratio > 80) return '#10B981';
    if (ratio > 50) return '#F59E0B';
    return '#DC2626';
  }

  onMount(() => { Promise.all([loadSecurityPolicy(), loadDevices(), loadEmergencyGrants(), loadProductModels(), loadAgentsIfAdmin()]); });

  async function loadSecurityPolicy() {
    try {
      const policy = await getSecurityPolicy();
      frpAccountIdsText = policy.frpAccountIds.join('\n');
      securityStatus = policy.frpEnabled
        ? `EFRP enabled with ${policy.frpAccountIds.length} admin ID(s).`
        : 'EFRP not configured. Add Google admin numeric IDs before production provisioning.';
    } catch (e) {
      securityError = e instanceof Error ? e.message : 'Failed to load security policy';
    }
  }

  async function loadDevices() {
    devicesLoading = true;
    inventoryError = null;
    try { devices = await listDevices(); }
    catch (e) { inventoryError = e instanceof Error ? e.message : 'Failed to load inventory'; }
    finally { devicesLoading = false; }
  }

  async function removeDevice(device: DeviceRow) {
    if (device.status !== 'in_stock') {
      inventoryError = 'Delete the linked customer account first. Sold devices cannot be removed directly.';
      return;
    }
    if (!confirm(`Delete ${device.imei}? This cannot be undone.`)) return;
    devicesLoading = true;
    inventoryError = null;
    try {
      await deleteDevice(device.id);
      devices = devices.filter(r => r.id !== device.id);
    } catch (e) {
      inventoryError = e instanceof Error ? e.message : 'Failed to delete device';
    } finally {
      devicesLoading = false;
    }
  }

  async function loadEmergencyGrants() {
    try { emergencyGrants = await listEmergencyReleases(); }
    catch { emergencyGrants = []; }
  }

  async function authorizeEmergencyRelease(device: DeviceRow) {
    const accountId = prompt('Deleted account ID, if known. Leave blank if unknown.', '')?.trim() || undefined;
    const reason = prompt('Reason for emergency release.', 'Accidental account deletion')?.trim() || 'Accidental account deletion';
    if (!confirm(`Authorize emergency release for ${device.imei}? The customer app will show a hidden release option only after it confirms this authorization.`)) return;
    devicesLoading = true;
    inventoryError = null;
    try {
      const grant = await grantEmergencyRelease({ imei: device.imei, accountId, reason });
      emergencyGrants = [grant, ...emergencyGrants.filter(g => g.imei !== grant.imei)];
    } catch (e) {
      inventoryError = e instanceof Error ? e.message : 'Failed to authorize emergency release';
    } finally {
      devicesLoading = false;
    }
  }

  async function submitManualEmergencyRelease() {
    manualEmergencyError = null;
    manualEmergencySuccess = null;
    const cleanImei = manualEmergencyImei.replace(/\D/g, '');
    if (!/^\d{15}$/.test(cleanImei)) {
      manualEmergencyError = 'Enter a valid 15-digit IMEI.';
      return;
    }
    manualEmergencyBusy = true;
    try {
      const grant = await grantEmergencyRelease({
        imei: cleanImei,
        reason: manualEmergencyReason.trim() || 'Accidental account deletion'
      });
      emergencyGrants = [grant, ...emergencyGrants.filter(g => g.imei !== grant.imei)];
      manualEmergencyImei = '';
      manualEmergencySuccess = `Emergency release authorized for ${cleanImei}. The locked phone can now unlock and uninstall Touch Base.`;
    } catch (e) {
      manualEmergencyError = e instanceof Error ? e.message : 'Failed to authorize emergency release';
    } finally {
      manualEmergencyBusy = false;
    }
  }

  async function triggerCustomerUpdatePush() {
    pushUpdateError = null;
    pushUpdateSuccess = null;
    pushingUpdate = true;
    try {
      const res = await pushCustomerUpdate();
      pushUpdateSuccess = `OTA update v${res.versionName} (${res.versionCode}) pushed to all online customer phones via FCM.`;
    } catch (e) {
      pushUpdateError = e instanceof Error ? e.message : 'Failed to push customer app update';
    } finally {
      pushingUpdate = false;
    }
  }

  async function revokeEmergencyByImei(imei: string) {
    if (!confirm(`Revoke emergency release authorization for ${imei}?`)) return;
    manualEmergencyError = null;
    manualEmergencySuccess = null;
    try {
      await revokeEmergencyRelease(imei);
      emergencyGrants = emergencyGrants.filter(g => g.imei !== imei);
    } catch (e) {
      manualEmergencyError = e instanceof Error ? e.message : 'Failed to revoke emergency release';
    }
  }

  async function revokeAuthorizedRelease(device: DeviceRow) {
    if (!confirm(`Revoke emergency release authorization for ${device.imei}?`)) return;
    devicesLoading = true;
    inventoryError = null;
    try {
      await revokeEmergencyRelease(device.imei);
      emergencyGrants = emergencyGrants.filter(g => g.imei !== device.imei);
    } catch (e) {
      inventoryError = e instanceof Error ? e.message : 'Failed to revoke emergency release';
    } finally {
      devicesLoading = false;
    }
  }

  async function saveSecurityPolicy() {
    isSavingSecurity = true;
    securityError = null;
    try {
      const ids = frpAccountIdsText.split(/[\s,]+/).map(id => id.trim()).filter(Boolean);
      const policy = await updateSecurityPolicy(ids);
      frpAccountIdsText = policy.frpAccountIds.join('\n');
      securityStatus = policy.frpEnabled
        ? `EFRP enabled with ${policy.frpAccountIds.length} admin ID(s). Generate fresh QRs after this change.`
        : 'EFRP is not configured.';
    } catch (e) {
      securityError = e instanceof Error ? e.message : 'Failed to save security policy';
    } finally { isSavingSecurity = false; }
  }

  async function loadProductModels() {
    if (!isAdmin) return;
    catalogLoading = true;
    catalogError = null;
    try { productModels = await listProductModels(); }
    catch (e) { catalogError = e instanceof Error ? e.message : 'Failed to load catalog'; }
    finally { catalogLoading = false; }
  }
  async function loadAgentsIfAdmin() {
    if (!isAdmin) return;
    agentsLoading = true;
    try {
      const res = await fetch('/api/agents', { headers: {} });
      if (res.ok) agents = await res.json();
      else agents = [];
    } catch { agents = []; }
    finally { agentsLoading = false; }
  }
  async function handleCreateProduct() {
    catalogError = null;
    if (!newProd.name.trim() || !newProd.model.trim()) { catalogError = 'Name and model required'; return; }
    const total = Math.round(parseFloat(newProd.totalGhs || '0')*100);
    const down = Math.round(parseFloat(newProd.downGhs || '0')*100);
    const daily = Math.round(parseFloat(newProd.dailyGhs || '0')*100);
    const term = parseInt(newProd.term || '0',10);
    if (!total || !daily || !term) { catalogError = 'Total, daily and term are required'; return; }
    if (down > total) { catalogError = 'Down payment cannot exceed total'; return; }
    creatingProd = true;
    try {
      const pm = await createProductModel({ name: newProd.name.trim(), model: newProd.model.trim(), totalAmount: total, downPayment: down, dailyRate: daily, termDays: term });
      productModels = [pm, ...productModels];
      newProd = { name: '', model: '', totalGhs: '', downGhs: '', dailyGhs: '', term: '' };
    } catch (e) { catalogError = e instanceof Error ? e.message : 'Create failed'; }
    finally { creatingProd = false; }
  }

  function openEditProduct(pm: ProductModel) {
    editProd = {
      id: pm.id,
      name: pm.name,
      model: pm.model,
      totalGhs: (pm.totalAmount / 100).toFixed(2),
      downGhs: (pm.downPayment / 100).toFixed(2),
      dailyGhs: (pm.dailyRate / 100).toFixed(2),
      term: String(pm.termDays),
      isActive: pm.isActive
    };
    catalogError = null;
    editProdModal = true;
  }

  async function handleSaveEditProduct() {
    catalogError = null;
    if (!editProd.name.trim() || !editProd.model.trim()) { catalogError = 'Name and model required'; return; }
    const total = Math.round(parseFloat(editProd.totalGhs || '0') * 100);
    const down = Math.round(parseFloat(editProd.downGhs || '0') * 100);
    const daily = Math.round(parseFloat(editProd.dailyGhs || '0') * 100);
    const term = parseInt(editProd.term || '0', 10);
    if (!total || !daily || !term) { catalogError = 'Total, daily and term are required'; return; }
    if (down > total) { catalogError = 'Down payment cannot exceed total'; return; }
    editingProd = true;
    try {
      const updated = await updateProductModel(editProd.id, {
        name: editProd.name.trim(),
        model: editProd.model.trim(),
        totalAmount: total,
        downPayment: down,
        dailyRate: daily,
        termDays: term,
        isActive: editProd.isActive
      });
      productModels = productModels.map(p => p.id === updated.id ? updated : p);
      editProdModal = false;
    } catch (e) {
      catalogError = e instanceof Error ? e.message : 'Update failed';
    } finally {
      editingProd = false;
    }
  }

  async function handleDeleteProduct(pm: ProductModel) {
    if (!confirm(`Delete product "${pm.name}" (${pm.model})? This cannot be undone.`)) return;
    catalogError = null;
    try {
      await deleteProductModel(pm.id);
      productModels = productModels.filter(p => p.id !== pm.id);
    } catch (e) {
      catalogError = e instanceof Error ? e.message : 'Delete failed';
    }
  }
  async function handleAssign(deviceId: string, agentId: string) {
    if (!agentId) return;
    assignBusyId = deviceId;
    inventoryError = null;
    try {
      await assignDevice(deviceId, agentId);
      await loadDevices();
    } catch (e) { inventoryError = e instanceof Error ? e.message : 'Assign failed'; }
    finally { assignBusyId = null; }
  }
  async function handleUnassign(deviceId: string) {
    assignBusyId = deviceId;
    inventoryError = null;
    try { await assignDevice(deviceId, null); await loadDevices(); }
    catch (e) { inventoryError = e instanceof Error ? e.message : 'Unassign failed'; }
    finally { assignBusyId = null; }
  }
</script>

<svelte:head><title>Inventory · Touch Base</title></svelte:head>

<div class="page">
  <TopBar searchPlaceholder="Search IMEI, model, customer…" />

  <PageHeader
    eyebrow="Hardware"
    title="Inventory"
    subtitle="Manage IMEIs, stock, and Device Owner provisioning."
  >
    <svelte:fragment slot="actions">
      <div class="flex flex-wrap items-center gap-2">
        <div class="flex items-center gap-1 rounded-lg border border-edge bg-surface-100 p-1" role="group" aria-label="View">
          <button type="button" aria-pressed={view === 'table'} on:click={() => view = 'table'} class="rounded-md px-3 py-1 text-xs font-medium transition {view === 'table' ? 'bg-surface-200 text-ink-primary shadow-sm' : 'text-ink-secondary hover:text-ink-primary'}">Table</button>
          <button type="button" aria-pressed={view === 'cards'} on:click={() => view = 'cards'} class="rounded-md px-3 py-1 text-xs font-medium transition {view === 'cards' ? 'bg-surface-200 text-ink-primary shadow-sm' : 'text-ink-secondary hover:text-ink-primary'}">Cards</button>
        </div>
        <button type="button" class="btn-outline" on:click={() => openProvision()}>
          <svg class="h-4 w-4" aria-hidden="true" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><rect x="3" y="3" width="7" height="7" rx="1"/><rect x="14" y="3" width="7" height="7" rx="1"/><rect x="3" y="14" width="7" height="7" rx="1"/><path d="M14 14h3v3M21 14v3M14 21h3M17 17h4v4"/></svg>
          Provision
        </button>
        {#if isAdmin}
        <button type="button" class="btn-primary" on:click={() => openAddDevice()}>
          <svg class="h-4 w-4" aria-hidden="true" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4"><path d="M12 5v14M5 12h14" stroke-linecap="round"/></svg>
          Add device
        </button>
        {:else}
        <span class="text-xs text-ink-muted hidden sm:inline">Your assigned devices only</span>
        {/if}
      </div>
    </svelte:fragment>
  </PageHeader>

  <!-- Stock summary -->
  <div class="kpi-grid mb-5">
    <div class="card min-w-0 p-4">
      <p class="kpi-label">Total IMEIs</p>
      <p class="kpi-value">{devices.length}</p>
    </div>
    <div class="card min-w-0 p-4">
      <p class="kpi-label">In stock</p>
      <p class="kpi-value !text-emerald">{inStockCount}</p>
    </div>
    <div class="card min-w-0 p-4">
      <p class="kpi-label">Assigned to agents</p>
      <p class="kpi-value">{assignedCount}</p>
    </div>
    <div class="card min-w-0 p-4">
      <p class="kpi-label">Active loans</p>
      <p class="kpi-value">{$customers.length}</p>
    </div>
  </div>

  {#if isAgentView}
    <div class="alert-info mb-5">You see only the {devices.length} phones assigned to you. Ask your admin to assign more IMEIs if you need stock.</div>
  {/if}

  <!-- Product catalog (admin controls pricing) -->
  {#if isAdmin}
  <div class="card mb-5 p-4 sm:p-5">
    <div class="card-header">
      <div>
        <p class="section-title">Product catalog · Admin-set pricing</p>
        <p class="mt-1 max-w-3xl text-xs text-ink-muted">Create a phone model once with its fixed price plan. Every IMEI linked to it inherits the locked terms — agents cannot change them.</p>
      </div>
      <button type="button" class="btn-outline btn-sm shrink-0" on:click={loadProductModels} disabled={catalogLoading}>{catalogLoading ? 'Loading…' : 'Refresh'}</button>
    </div>
    {#if catalogError}<p class="mt-2 break-words text-xs text-crimson" role="alert">{catalogError}</p>{/if}
    <div class="mt-4 grid grid-cols-1 items-end gap-3 min-[480px]:grid-cols-2 lg:grid-cols-5">
      <div class="min-w-0"><label class="label mb-1 block" for="np-name">Catalog name</label><input id="np-name" class="input !py-1.5 text-xs" bind:value={newProd.name} placeholder="Samsung A07" /></div>
      <div class="min-w-0"><label class="label mb-1 block" for="np-model">Model</label><input id="np-model" class="input !py-1.5 text-xs" bind:value={newProd.model} placeholder="A07 4/64" /></div>
      <div class="min-w-0"><label class="label mb-1 block" for="np-total">Total GH₵</label><input id="np-total" class="input !py-1.5 text-xs" type="number" inputmode="decimal" bind:value={newProd.totalGhs} placeholder="1500" /></div>
      <div class="min-w-0"><label class="label mb-1 block" for="np-down">Down GH₵</label><input id="np-down" class="input !py-1.5 text-xs" type="number" inputmode="decimal" bind:value={newProd.downGhs} placeholder="300" /></div>
      <div class="min-w-0"><label class="label mb-1 block" for="np-daily">Daily / Term</label><div class="flex gap-1"><input id="np-daily" class="input !py-1.5 text-xs min-w-0 flex-1" type="number" inputmode="decimal" bind:value={newProd.dailyGhs} placeholder="10" /><input aria-label="Term (days)" class="input !py-1.5 text-xs !w-20 shrink-0" type="number" inputmode="numeric" bind:value={newProd.term} placeholder="120" /></div></div>
    </div>
    <div class="mt-3 flex justify-end"><button type="button" class="btn-primary btn-sm" on:click={handleCreateProduct} disabled={creatingProd}>{creatingProd ? 'Creating…' : 'Create product'}</button></div>
    {#if productModels.length > 0}
    <div class="table-wrap mt-4 rounded-lg border border-edge">
      <table class="data-table min-w-[640px]">
        <thead><tr><th>Name</th><th>Model</th><th>Total</th><th>Down</th><th>Daily</th><th>Term</th><th class="text-right">Actions</th></tr></thead>
        <tbody>
          {#each productModels as pm (pm.id)}
            <tr>
              <td class="text-xs font-medium"><span class="block max-w-[12rem] truncate" title={pm.name}>{pm.name}</span></td>
              <td class="text-xs"><span class="block max-w-[10rem] truncate" title={pm.model}>{pm.model}</span></td>
              <td class="num text-xs">{formatCurrency(pm.totalAmount)}</td>
              <td class="num text-xs">{formatCurrency(pm.downPayment)}</td>
              <td class="num text-xs">{formatCurrency(pm.dailyRate)}</td>
              <td class="num text-xs">{pm.termDays}d</td>
              <td class="text-right">
                <div class="flex flex-nowrap items-center justify-end gap-1">
                  <button type="button" class="btn-outline btn-sm" on:click={() => openEditProduct(pm)}>Edit</button>
                  <button type="button" class="btn-outline btn-sm text-crimson hover:bg-crimson/10" on:click={() => handleDeleteProduct(pm)}>Delete</button>
                </div>
              </td>
            </tr>
          {/each}
        </tbody>
      </table>
    </div>
    {:else if !catalogLoading}<p class="mt-3 text-xs text-ink-muted">No products yet — create Samsung A07 as the first.</p>{/if}
  </div>
  {/if}

  <!-- Security policy -->
  <div class="card mb-5 p-4 sm:p-5">
    <div class="flex flex-col gap-4 lg:flex-row lg:items-start lg:justify-between">
      <div class="min-w-0 max-w-xl">
        <p class="section-title">Production security policy</p>
        <p class="mt-1 text-sm text-ink-secondary">
          EFRP Google admin numeric IDs are embedded in Device Owner QRs. Use numeric IDs only (not emails).
        </p>
        <p class="mt-2 break-words text-xs {securityStatus.startsWith('EFRP enabled') ? 'text-emerald' : 'text-amber'}">{securityStatus}</p>
        {#if securityError}<p class="mt-1 break-words text-xs text-crimson" role="alert">{securityError}</p>{/if}
      </div>
      <div class="w-full lg:max-w-md">
        <textarea
          bind:value={frpAccountIdsText} rows="3"
          aria-label="EFRP Google admin numeric IDs"
          class="input font-mono text-xs"
          placeholder="One Google numeric user ID per line"
        ></textarea>
        <div class="mt-2 flex justify-end">
          <button type="button" class="btn-primary" on:click={saveSecurityPolicy} disabled={isSavingSecurity}>
            {isSavingSecurity ? 'Saving…' : 'Save policy'}
          </button>
        </div>
      </div>
    </div>
  </div>

  <!-- Inventory table/cards -->
  {#if inventoryError}
    <div class="mb-4 alert-error" role="alert">{inventoryError}</div>
  {/if}

  {#if canDeleteDevices}
  <div class="card p-4 sm:p-5">
    <div class="flex flex-wrap items-start justify-between gap-4">
      <div class="max-w-xl">
        <p class="text-xs font-semibold uppercase tracking-wider text-amber">Emergency Device Release</p>
        <p class="mt-1 text-xs text-ink-muted">
          Recover a locked phone whose customer account (or device record) was accidentally deleted. Enter its 15-digit IMEI below to authorize removal of Touch Base Device Owner management.
        </p>
      </div>
      <div class="flex w-full flex-col gap-2 sm:w-auto sm:flex-row sm:items-center">
        <input
          type="text"
          inputmode="numeric"
          maxlength="15"
          class="input sm:w-52 font-mono text-xs"
          placeholder="15-digit IMEI"
          bind:value={manualEmergencyImei}
          disabled={manualEmergencyBusy}
        />
        <input
          type="text"
          class="input sm:w-56 text-xs"
          placeholder="Reason"
          bind:value={manualEmergencyReason}
          disabled={manualEmergencyBusy}
        />
        <button
          type="button"
          class="btn-primary btn-sm whitespace-nowrap"
          on:click={submitManualEmergencyRelease}
          disabled={manualEmergencyBusy}
        >
          {manualEmergencyBusy ? 'Authorizing…' : 'Authorize Emergency Release'}
        </button>
      </div>
    </div>

    {#if manualEmergencyError}
      <p class="mt-2 text-xs text-crimson">{manualEmergencyError}</p>
    {/if}
    {#if manualEmergencySuccess}
      <p class="mt-2 text-xs text-emerald">{manualEmergencySuccess}</p>
    {/if}

    <div class="mt-3 flex flex-wrap items-center justify-between gap-3 border-t border-edge pt-3">
      <p class="text-xs text-ink-muted">
        Locked phone running an older app build? Broadcast an immediate OTA update over FCM so it downloads the latest customer APK right away.
      </p>
      <button
        type="button"
        class="btn-outline btn-sm whitespace-nowrap"
        on:click={triggerCustomerUpdatePush}
        disabled={pushingUpdate}
      >
        {pushingUpdate ? 'Pushing OTA…' : 'Push Customer Update (OTA)'}
      </button>
    </div>
    {#if pushUpdateError}
      <p class="mt-2 text-xs text-crimson">{pushUpdateError}</p>
    {/if}
    {#if pushUpdateSuccess}
      <p class="mt-2 text-xs text-emerald">{pushUpdateSuccess}</p>
    {/if}

    {#if emergencyGrants.length > 0}
      <div class="mt-3 border-t border-edge pt-3">
        <p class="text-[11px] font-semibold uppercase tracking-wider text-ink-muted">Active emergency releases ({emergencyGrants.length})</p>
        <div class="mt-2 flex flex-wrap gap-2">
          {#each emergencyGrants as grant (grant.id)}
            <div class="inline-flex items-center gap-2 rounded-lg border border-amber/30 bg-amber/10 px-2.5 py-1 text-xs">
              <span class="font-mono font-semibold text-ink-primary">{grant.imei}</span>
              <span class="text-ink-muted">{grant.reason}</span>
              <button
                type="button"
                class="text-crimson hover:underline"
                on:click={() => revokeEmergencyByImei(grant.imei)}
              >
                Revoke
              </button>
            </div>
          {/each}
        </div>
      </div>
    {/if}
  </div>
  {/if}

  <div class="card overflow-hidden">
    <div class="flex flex-wrap items-center justify-between gap-3 border-b border-edge px-4 py-3 sm:px-5">
      <div class="min-w-0">
        <p class="text-sm font-semibold text-ink-primary">IMEI inventory</p>
        <p class="text-xs text-ink-muted"><span class="tabular-nums">{devices.length}</span> records · <span class="tabular-nums">{inStockCount}</span> in stock</p>
      </div>
      <button type="button" class="btn-outline btn-sm" on:click={loadDevices} disabled={devicesLoading}>
        {devicesLoading ? 'Refreshing…' : 'Refresh'}
      </button>
    </div>

  {#if view === 'table'}
    <div class="table-wrap">
      <table class="data-table min-w-[980px]">
        <thead>
          <tr>
            <th>IMEI</th>
            <th>Model</th>
            <th>Pricing</th>
            <th>Assigned to</th>
            <th>Status</th>
            <th>Added</th>
            <th class="text-right">Actions</th>
          </tr>
        </thead>
        <tbody>
          {#if devicesLoading && devices.length === 0}
            {#each [0, 1, 2, 3] as i (i)}
              <tr><td colspan="7"><div class="skeleton h-6 w-full"></div></td></tr>
            {/each}
          {:else if devices.length === 0}
            <tr><td colspan="7" class="py-12 text-center">
              <p class="text-sm text-ink-primary">No devices yet</p>
              <p class="mt-1 text-xs text-ink-muted">Add IMEIs to your inventory to begin selling.</p>
              <button type="button" class="btn-primary mt-3" on:click={() => openAddDevice()}>+ Add device</button>
            </td></tr>
          {:else}
            {#each devices as device (device.id)}
              <tr class="hover:bg-hover transition-colors">
                <td class="num font-mono text-xs text-ink-secondary">{device.imei}</td>
                <td class="text-sm text-ink-primary"><span class="block max-w-[12rem] truncate" title={device.model}>{device.model}</span>{#if device.productName}<span class="block max-w-[12rem] truncate text-[10px] text-ink-muted" title={device.productName}>{device.productName}</span>{/if}</td>
                <td class="text-xs">
                  {#if device.totalAmount != null}
                    <span class="num font-semibold text-ink-primary">{formatCurrency(device.totalAmount)}</span>
                    <span class="block max-w-[13rem] text-[10px] leading-tight text-ink-muted">Down {device.downPayment != null ? formatCurrency(device.downPayment) : '—'} · {device.dailyRate != null ? formatCurrency(device.dailyRate) : '—'}/d · {device.termDays ?? '—'}d</span>
                  {:else}
                    <span class="whitespace-nowrap font-medium text-amber">No pricing</span>
                    {#if isAdmin}<span class="block text-[10px] text-ink-muted">Set via Add device → product</span>{/if}
                  {/if}
                </td>
                <td class="text-xs">
                  {#if device.assignedToName}
                    <span class="block max-w-[11rem] truncate font-medium text-ink-primary" title={device.assignedToName}>{device.assignedToName}</span>
                  {:else if device.assignedTo}
                    <span class="font-mono text-[11px]">{device.assignedTo.slice(0,8)}…</span>
                  {:else}
                    <span class="text-ink-muted">Unassigned</span>
                  {/if}
                  {#if isAdmin && device.status === 'in_stock'}
                    <div class="mt-1 flex items-center gap-1">
                      <select aria-label="Assign device to agent" class="input !w-auto max-w-[9rem] !py-0.5 !px-1 text-[11px]" value={device.assignedTo ?? ''} on:change={(e) => handleAssign(device.id, (e.target as HTMLSelectElement).value)} disabled={assignBusyId === device.id}>
                        <option value="">{agentsLoading ? 'Loading…' : 'Assign to…'}</option>
                        {#each agents as ag}<option value={ag.id}>{ag.name}</option>{/each}
                      </select>
                      {#if device.assignedTo}<button type="button" aria-label="Unassign device" title="Unassign" class="flex h-6 w-6 shrink-0 items-center justify-center rounded-md text-sm text-crimson hover:bg-crimson/10" disabled={assignBusyId===device.id} on:click={() => handleUnassign(device.id)}>×</button>{/if}
                    </div>
                  {/if}
                </td>
                <td><span class="capitalize {device.status === 'in_stock' ? 'chip-emerald' : 'chip-amber'}">{device.status.replace('_', ' ')}</span></td>
                <td class="text-xs text-ink-muted">
                  <span class="num">{formatDate(device.createdAt)}</span>
                  {#if device.registeredByName}
                    <p class="mt-0.5 max-w-[10rem] truncate text-[11px] text-ink-muted" title={device.registeredByName}>by {device.registeredByName}</p>
                  {/if}
                  {#if regLocationUrl(device)}
                    <a href={regLocationUrl(device)} target="_blank" rel="noreferrer" class="mt-0.5 inline-flex items-center gap-0.5 text-[11px] text-sky hover:underline">
                      <svg class="h-3 w-3" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8"><path d="M12 21s-7-5.1-7-11a7 7 0 1114 0c0 5.9-7 11-7 11z"/><circle cx="12" cy="10" r="2.6"/></svg>
                      GPS
                    </a>
                  {/if}
                </td>
                <td class="text-right">
                  <div class="flex flex-nowrap justify-end gap-1.5">
                    {#if device.status === 'in_stock'}
                      <button type="button" class="btn-primary btn-sm" on:click={() => openNewLoan({ imei: device.imei, deviceModel: device.model })}>Enroll</button>
                      <button type="button" class="btn-outline btn-sm" on:click={() => openProvision(device.imei)}>Provision</button>
                      {#if canDeleteDevices}
                        {#if emergencyGrantByImei.has(device.imei)}
                          <button type="button" class="btn-outline btn-sm text-amber hover:bg-amber/10" disabled={devicesLoading} on:click={() => revokeAuthorizedRelease(device)}>Revoke Emergency</button>
                        {:else}
                          <button type="button" class="btn-outline btn-sm" disabled={devicesLoading} on:click={() => authorizeEmergencyRelease(device)}>Emergency Release</button>
                        {/if}
                        <button type="button" class="btn-outline btn-sm text-crimson hover:bg-crimson/10" disabled={devicesLoading} on:click={() => removeDevice(device)}>Delete</button>
                      {/if}
                    {:else}
                      <span class="block max-w-[12rem] truncate text-xs text-ink-muted" title="Sold to {device.customerName || 'customer'}">Sold to {device.customerName || 'customer'}</span>
                      {#if canDeleteDevices && !device.customerName}
                        {#if emergencyGrantByImei.has(device.imei)}
                          <button type="button" class="btn-outline btn-sm text-amber hover:bg-amber/10" disabled={devicesLoading} on:click={() => revokeAuthorizedRelease(device)}>Revoke Emergency</button>
                        {:else}
                          <button type="button" class="btn-outline btn-sm" disabled={devicesLoading} on:click={() => authorizeEmergencyRelease(device)}>Emergency Release</button>
                        {/if}
                      {/if}
                    {/if}
                  </div>
                </td>
              </tr>
            {/each}
          {/if}
        </tbody>
      </table>
    </div>
  {:else}
    {#if devices.length === 0}
      <div class="empty-state">
        <p class="text-sm text-ink-primary">{devicesLoading ? 'Loading devices…' : 'No devices yet'}</p>
      </div>
    {:else}
    <div class="grid grid-cols-1 gap-3 p-3 sm:grid-cols-2 sm:p-4 xl:grid-cols-3">
      {#each devices as device (device.id)}
        <article class="card card-hover flex min-w-0 flex-col p-4">
          <header class="flex items-start justify-between gap-2">
            <div class="min-w-0">
              <p class="truncate text-sm font-semibold text-ink-primary" title={device.model}>{device.model}</p>
              <p class="truncate font-mono text-xs text-ink-muted">{device.imei}</p>
            </div>
            <span class="capitalize {device.status === 'in_stock' ? 'chip-emerald' : 'chip-amber'}">{device.status.replace('_', ' ')}</span>
          </header>
          <p class="mt-3 break-words text-xs text-ink-muted">
            Added <span class="num">{formatDate(device.createdAt)}</span>{#if device.registeredByName} by {device.registeredByName}{/if}
            {#if regLocationUrl(device)}
              · <a href={regLocationUrl(device)} target="_blank" rel="noreferrer" class="text-sky hover:underline">GPS</a>
            {/if}
          </p>
          {#if device.status === 'in_stock'}
            <div class="mt-auto flex flex-wrap gap-2 pt-3">
              <button type="button" class="btn-primary btn-sm flex-1" on:click={() => openNewLoan({ imei: device.imei, deviceModel: device.model })}>Enroll</button>
              <button type="button" class="btn-outline btn-sm" on:click={() => openProvision(device.imei)}>Provision</button>
              {#if canDeleteDevices}
                {#if emergencyGrantByImei.has(device.imei)}
                  <button type="button" class="btn-outline btn-sm text-amber hover:bg-amber/10" disabled={devicesLoading} on:click={() => revokeAuthorizedRelease(device)}>Revoke Emergency</button>
                {:else}
                  <button type="button" class="btn-outline btn-sm" disabled={devicesLoading} on:click={() => authorizeEmergencyRelease(device)}>Emergency Release</button>
                {/if}
              {/if}
            </div>
          {:else if device.customerName}
            <p class="mt-3 truncate text-xs text-ink-secondary" title={device.customerName}>Sold to <span class="font-medium text-ink-primary">{device.customerName}</span></p>
          {/if}
        </article>
      {/each}
    </div>
    {/if}
  {/if}
  </div>

  {#if editProdModal}
  <div class="fixed inset-0 z-50 flex items-end justify-center bg-black/60 backdrop-blur-sm sm:items-center sm:p-4" role="dialog" aria-modal="true" aria-labelledby="edit-prod-title">
    <div class="card max-h-[92vh] w-full max-w-lg overflow-y-auto overscroll-contain rounded-b-none p-5 shadow-2xl sm:max-h-[90vh] sm:rounded-xl sm:p-6">
      <div class="flex items-center justify-between gap-3 border-b border-edge pb-3">
        <h3 id="edit-prod-title" class="min-w-0 truncate text-base font-semibold text-ink-primary">Edit Product Model</h3>
        <button type="button" class="btn-ghost btn-icon h-8 w-8" aria-label="Close" on:click={() => editProdModal = false}>
          <svg aria-hidden="true" class="w-5 h-5" fill="none" stroke="currentColor" viewBox="0 0 24 24"><path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M6 18L18 6M6 6l12 12"/></svg>
        </button>
      </div>

      {#if catalogError}
        <div class="mt-3 alert-error !text-xs" role="alert">{catalogError}</div>
      {/if}

      <div class="mt-4 grid grid-cols-1 gap-3 sm:grid-cols-2">
        <div class="sm:col-span-2">
          <label class="label mb-1 block" for="ep-name">Catalog Name</label>
          <input id="ep-name" class="input" bind:value={editProd.name} placeholder="e.g. Samsung Galaxy A07" />
        </div>
        <div class="sm:col-span-2">
          <label class="label mb-1 block" for="ep-model">Phone Model</label>
          <input id="ep-model" class="input" bind:value={editProd.model} placeholder="e.g. A07 4/64" />
        </div>
        <div>
          <label class="label mb-1 block" for="ep-total">Total Price (GH₵)</label>
          <input id="ep-total" class="input" inputmode="decimal" type="number" step="0.01" bind:value={editProd.totalGhs} placeholder="1500" />
        </div>
        <div>
          <label class="label mb-1 block" for="ep-down">Down Payment (GH₵)</label>
          <input id="ep-down" class="input" inputmode="decimal" type="number" step="0.01" bind:value={editProd.downGhs} placeholder="300" />
        </div>
        <div>
          <label class="label mb-1 block" for="ep-daily">Daily Rate (GH₵)</label>
          <input id="ep-daily" class="input" inputmode="decimal" type="number" step="0.01" bind:value={editProd.dailyGhs} placeholder="10" />
        </div>
        <div>
          <label class="label mb-1 block" for="ep-term">Term (Days)</label>
          <input id="ep-term" class="input" inputmode="numeric" type="number" bind:value={editProd.term} placeholder="120" />
        </div>
      </div>

      <div class="mt-6 flex flex-wrap justify-end gap-2">
        <button type="button" class="btn-outline" on:click={() => editProdModal = false} disabled={editingProd}>Cancel</button>
        <button type="button" class="btn-primary" on:click={handleSaveEditProduct} disabled={editingProd}>
          {editingProd ? 'Saving…' : 'Save Changes'}
        </button>
      </div>
    </div>
  </div>
  {/if}
</div>
