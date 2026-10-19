<script lang="ts">
  import '../app.css';
  import { onMount } from 'svelte';
  import { goto } from '$app/navigation';
  import { page } from '$app/stores';
  import Sidebar from '$lib/components/layout/Sidebar.svelte';
  import NewLoanModal from '$lib/components/NewLoanModal.svelte';
  import AddDeviceModal from '$lib/components/AddDeviceModal.svelte';
  import ProvisionModal from '$lib/components/ProvisionModal.svelte';
  import { error, load } from '$lib/stores/customers';
  import { loadPayments } from '$lib/stores/payments';
  import { dealer, isAuthenticated, initAuth } from '$lib/stores/auth';
  import {
    newLoanOpen, addDeviceOpen, provisionOpen, provisionInitialImei,
    openProvision, openNewLoan
  } from '$lib/stores/ui';

  let ready = false;
  let loaded = false;

  onMount(() => {
    initAuth();
    ready = true;
  });

  const PUBLIC_PATHS = ['/login', '/register'];

  $: if (ready && !$isAuthenticated && !PUBLIC_PATHS.includes($page.url.pathname)) {
    goto('/login');
  }
  $: if (ready && $isAuthenticated && $page.url.pathname === '/login') {
    goto('/');
  }
  $: if ($isAuthenticated && !loaded) {
    loaded = true;
    load();
    loadPayments();
  }

  function closeLoan() { newLoanOpen.set(false); }
  function closeDevice() { addDeviceOpen.set(false); load(); }
  function closeProvision() { provisionOpen.set(false); provisionInitialImei.set(''); }

  function onLoanProvision(e: CustomEvent) {
    closeLoan();
    if (e?.detail?.imei) openProvision(e.detail.imei);
  }

  function onDeviceEnroll(e: CustomEvent) {
    closeDevice();
    openNewLoan(e?.detail || {});
  }
</script>

{#if $page.url.pathname === '/login' || !$isAuthenticated}
  <slot />
{:else}
  <a
    href="#main-content"
    class="sr-only focus:not-sr-only focus:fixed focus:left-3 focus:top-3 focus:z-[60] focus:rounded-lg focus:bg-surface-200 focus:px-3 focus:py-2 focus:text-sm focus:font-medium focus:text-ink-primary focus:shadow-card-hover"
  >Skip to content</a>
  <div class="flex min-h-screen min-w-0 flex-col md:flex-row">
    <Sidebar />

    <!-- overflow-x-clip (not hidden) so the sticky TopBar inside pages keeps working. -->
    <main id="main-content" class="relative min-w-0 flex-1 overflow-x-clip">
      {#if $error}
        <div class="alert-error m-4 sm:m-6" role="alert">
          <svg class="mt-0.5 h-4 w-4 shrink-0" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" aria-hidden="true">
            <circle cx="12" cy="12" r="9" /><path d="M12 8v4m0 4h.01" stroke-linecap="round" />
          </svg>
          <span class="min-w-0 flex-1">{$error}</span>
        </div>
      {/if}
      <slot />
    </main>
  </div>

  <NewLoanModal open={$newLoanOpen} on:close={closeLoan} on:provision={onLoanProvision} />
  <AddDeviceModal open={$addDeviceOpen} on:close={closeDevice} on:enroll={onDeviceEnroll} />
  <ProvisionModal open={$provisionOpen} initialImei={$provisionInitialImei} on:close={closeProvision} />
{/if}
