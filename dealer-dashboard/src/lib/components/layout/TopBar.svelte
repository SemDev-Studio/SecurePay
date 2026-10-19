<script lang="ts">
  import { page } from '$app/stores';
  import { onMount } from 'svelte';
  import { apiClient } from '$lib/api/client';
  import { customers } from '$lib/stores/customers';
  import ThemeToggle from '$lib/components/ui/ThemeToggle.svelte';
  import { sidebarOpen } from '$lib/stores/ui';

  export let searchPlaceholder: string = 'Search customers, IMEI, references…';
  export let showSearch: boolean = true;

  interface ApiNotification {
    id: string;
    type: string;
    title: string;
    message: string;
    isRead: boolean;
    createdAt: number;
  }

  let notifications: ApiNotification[] = [];
  let notificationsOpen = false;

  onMount(() => {
    fetchNotifications();
    const interval = setInterval(fetchNotifications, 60000);
    return () => clearInterval(interval);
  });

  async function fetchNotifications() {
    try {
      const res = await apiClient('/api/notifications');
      if (res.ok) notifications = await res.json();
    } catch { /* silent */ }
  }

  $: pathname = $page.url.pathname;
  $: crumbs = pathname === '/' ? [{ label: 'Overview' }]
    : pathname.split('/').filter(Boolean).map((part) => ({ label: prettify(part) }));

  function prettify(segment: string): string {
    return segment.replace(/-/g, ' ').replace(/\b\w/g, (m) => m.toUpperCase());
  }

  $: unreadCount = notifications.filter(n => !n.isRead).length;

  let menuEl: HTMLDivElement | undefined;

  function onWindowClick(e: MouseEvent) {
    if (!notificationsOpen || !menuEl) return;
    const target = e.target;
    if (target instanceof Node && !menuEl.contains(target)) notificationsOpen = false;
  }

  function onWindowKey(e: KeyboardEvent) {
    if (e.key === 'Escape' && notificationsOpen) notificationsOpen = false;
  }
</script>

<svelte:window on:click={onWindowClick} on:keydown={onWindowKey} />

<!-- Bleeds over the parent .page padding so the bar spans the full content width
     and stays pinned while the page scrolls. Negative margins mirror .page in app.css. -->
<header
  class="glass sticky top-0 z-30 -mx-4 -mt-5 mb-5 border-b border-edge sm:-mx-6 sm:-mt-6 sm:mb-6 lg:-mx-8 xl:-mx-10"
>
  <div class="flex min-h-[3.5rem] min-w-0 items-center gap-2 px-4 py-2.5 sm:px-6 lg:px-8 xl:px-10">
    <button
      type="button"
      class="btn-ghost btn-icon -ml-1.5 md:hidden"
      on:click={() => sidebarOpen.set(true)}
      aria-label="Open navigation"
    >
      <svg class="h-5 w-5" fill="none" viewBox="0 0 24 24" stroke="currentColor" stroke-width="2" aria-hidden="true">
        <path stroke-linecap="round" stroke-linejoin="round" d="M4 6h16M4 12h16M4 18h16" />
      </svg>
    </button>

    <nav class="hidden min-w-0 flex-1 items-center gap-1.5 text-sm md:flex" aria-label="Breadcrumb">
      <span class="shrink-0 text-ink-muted">Touch Base</span>
      <svg class="h-3.5 w-3.5 shrink-0 text-ink-muted" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" aria-hidden="true">
        <path d="M9 6l6 6-6 6" stroke-linecap="round" stroke-linejoin="round" />
      </svg>
      {#each crumbs as c, i (i)}
        <span
          class="truncate {i === crumbs.length - 1 ? 'font-semibold text-ink-primary' : 'text-ink-secondary'}"
          aria-current={i === crumbs.length - 1 ? 'page' : undefined}
        >
          {c.label}
        </span>
        {#if i < crumbs.length - 1}
          <svg class="h-3.5 w-3.5 shrink-0 text-ink-muted" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" aria-hidden="true">
            <path d="M9 6l6 6-6 6" stroke-linecap="round" stroke-linejoin="round" />
          </svg>
        {/if}
      {/each}
    </nav>

    <p class="min-w-0 flex-1 truncate text-base font-semibold text-ink-primary md:hidden">
      {crumbs[crumbs.length - 1]?.label}
    </p>

    <div class="ml-auto flex shrink-0 items-center gap-1.5 sm:gap-2">
      {#if showSearch}
        <label class="relative hidden items-center lg:flex">
          <span class="sr-only">Search</span>
          <svg class="pointer-events-none absolute left-3 h-4 w-4 text-ink-muted" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" aria-hidden="true">
            <circle cx="11" cy="11" r="7" />
            <path d="M20 20l-3.5-3.5" stroke-linecap="round" />
          </svg>
          <input type="search" class="input w-60 pl-9 xl:w-72" placeholder={searchPlaceholder} />
        </label>
      {/if}

      <ThemeToggle />

      <div class="relative" bind:this={menuEl}>
        <button
          type="button"
          class="btn-ghost btn-icon relative"
          aria-label={unreadCount > 0 ? `Notifications, ${unreadCount} unread` : 'Notifications'}
          aria-haspopup="true"
          aria-expanded={notificationsOpen}
          on:click={() => (notificationsOpen = !notificationsOpen)}
        >
          <svg class="h-[18px] w-[18px]" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" aria-hidden="true">
            <path d="M6 8a6 6 0 0112 0c0 7 3 9 3 9H3s3-2 3-9M10 21a2 2 0 004 0" stroke-linecap="round" stroke-linejoin="round" />
          </svg>
          {#if unreadCount > 0}
            <span class="absolute right-0.5 top-0.5 flex h-4 min-w-[1rem] items-center justify-center rounded-full bg-crimson px-1 text-[10px] font-semibold leading-none text-white ring-2 ring-surface-200">
              {unreadCount > 9 ? '9+' : unreadCount}
            </span>
          {/if}
        </button>
        {#if notificationsOpen}
          <div
            class="absolute right-0 top-full z-50 mt-2 w-[min(22rem,calc(100vw-1.5rem))] overflow-hidden rounded-xl border border-edge bg-surface-200 shadow-card-hover animate-fade-in"
            role="menu"
          >
            <div class="flex items-center justify-between gap-3 border-b border-edge px-4 py-3">
              <p class="text-sm font-semibold text-ink-primary">Notifications</p>
              <a href="/notifications" class="shrink-0 text-xs font-medium text-emerald hover:underline" on:click={() => notificationsOpen = false}>View all</a>
            </div>
            {#if notifications.length === 0}
              <div class="px-4 py-8 text-center">
                <svg class="mx-auto mb-2 h-8 w-8 text-ink-muted" fill="none" viewBox="0 0 24 24" stroke="currentColor" stroke-width="1.5" aria-hidden="true">
                  <path stroke-linecap="round" stroke-linejoin="round" d="M15 17h5l-1.405-1.405A2.032 2.032 0 0118 14.158V11a6.002 6.002 0 00-4-5.659V5a2 2 0 10-4 0v.341C7.67 6.165 6 8.388 6 11v3.159c0 .538-.214 1.055-.595 1.436L4 17h5m6 0v1a3 3 0 11-6 0v-1m6 0H9" />
                </svg>
                <p class="text-sm text-ink-muted">You're all caught up</p>
              </div>
            {:else}
              <ul class="max-h-[min(20rem,60vh)] overflow-y-auto overscroll-contain">
                {#each notifications.slice(0, 10) as n (n.id)}
                  <li class="flex items-start gap-3 border-b border-edge px-4 py-3 last:border-b-0 hover:bg-hover">
                    {#if !n.isRead}
                      <span class="mt-1.5 h-2 w-2 shrink-0 rounded-full bg-emerald" aria-label="Unread"></span>
                    {:else}
                      <span class="mt-1.5 h-2 w-2 shrink-0 rounded-full bg-edge-strong" aria-hidden="true"></span>
                    {/if}
                    <div class="min-w-0 flex-1">
                      <p class="break-words text-sm font-medium text-ink-primary">{n.title}</p>
                      <p class="mt-0.5 line-clamp-2 break-words text-xs text-ink-secondary">{n.message}</p>
                    </div>
                  </li>
                {/each}
              </ul>
            {/if}
          </div>
        {/if}
      </div>
    </div>
  </div>
</header>
