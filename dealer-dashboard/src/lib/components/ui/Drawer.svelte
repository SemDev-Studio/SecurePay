<script lang="ts">
  import { fade, fly } from 'svelte/transition';
  import { quintOut } from 'svelte/easing';

  export let open = false;
  export let onClose: () => void = () => {};
  export let title: string = '';
  export let width: string = 'max-w-md';

  function handleKey(e: KeyboardEvent) {
    if (open && e.key === 'Escape') onClose();
  }
</script>

<svelte:window on:keydown={handleKey} />

{#if open}
  <div
    class="fixed inset-0 z-40 flex justify-end"
    transition:fade={{ duration: 180 }}
  >
    <button
      type="button"
      class="absolute inset-0 h-full w-full cursor-default border-0 p-0"
      style="background: var(--overlay-bg); backdrop-filter: blur(4px);"
      aria-label="Close {title}"
      on:click={onClose}
    ></button>
    <div
      role="dialog"
      aria-modal="true"
      aria-labelledby="drawer-title"
      class="relative flex h-full w-full {width} min-w-0 flex-col border-l border-edge bg-surface-200 shadow-card-hover"
      transition:fly={{ x: 360, duration: 280, easing: quintOut }}
    >
      <header class="flex shrink-0 items-center justify-between gap-3 border-b border-edge px-4 py-4 sm:px-6 sm:py-5">
        <h2 id="drawer-title" class="min-w-0 flex-1 truncate text-lg font-semibold text-ink-primary" {title}>{title}</h2>
        <button
          type="button"
          class="btn-ghost btn-icon h-8 w-8"
          on:click={onClose}
          aria-label="Close drawer"
        >
          <svg class="h-4 w-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" aria-hidden="true">
            <path d="M6 6l12 12M6 18L18 6" stroke-linecap="round" />
          </svg>
        </button>
      </header>
      <div class="min-h-0 flex-1 overflow-y-auto overscroll-contain p-4 sm:p-6">
        <slot name="body" />
      </div>
      {#if $$slots.footer}
        <footer class="glass flex shrink-0 flex-wrap items-center gap-2 border-t border-edge px-4 py-3 pb-safe sm:px-6 sm:py-4">
          <slot name="footer" />
        </footer>
      {/if}
    </div>
  </div>
{/if}
