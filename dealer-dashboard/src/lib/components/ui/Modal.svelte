<script lang="ts">
  import { createEventDispatcher } from 'svelte';

  export let open = false;
  export let title = '';
  export let size: 'sm' | 'md' | 'lg' | 'xl' = 'md';
  export let dismissible = true;

  const dispatch = createEventDispatcher();

  function close() {
    if (!dismissible) return;
    dispatch('close');
  }

  function onKey(e: KeyboardEvent) {
    if (open && e.key === 'Escape') close();
  }

  $: sizeClass = {
    sm: 'sm:max-w-sm',
    md: 'sm:max-w-lg',
    lg: 'sm:max-w-2xl',
    xl: 'sm:max-w-4xl'
  }[size];
</script>

<svelte:window on:keydown={onKey} />

{#if open}
  <div
    class="fixed inset-0 z-50 flex items-end justify-center p-0 sm:items-center sm:p-4"
    role="dialog"
    aria-modal="true"
    aria-label={title || undefined}
  >
    <button
      type="button"
      class="absolute inset-0 h-full w-full cursor-default border-0 bg-black/50 p-0 backdrop-blur-sm"
      aria-label="Close dialog"
      tabindex="-1"
      on:click={close}
    ></button>

    <div
      class="relative flex w-full min-w-0 {sizeClass} max-h-[92vh] flex-col overflow-hidden rounded-t-2xl border border-edge bg-surface-200 shadow-card-hover animate-fade-in supports-[height:100dvh]:max-h-[92dvh] sm:max-h-[90vh] sm:rounded-xl sm:supports-[height:100dvh]:max-h-[90dvh]"
    >
      {#if title}
        <div class="flex shrink-0 items-center justify-between gap-3 border-b border-edge px-4 py-3.5 sm:px-5 sm:py-4">
          <h3 class="min-w-0 flex-1 truncate text-base font-semibold text-ink-primary" {title}>{title}</h3>
          {#if dismissible}
            <button
              type="button"
              class="btn-ghost btn-icon h-8 w-8"
              aria-label="Close"
              on:click={close}
            >
              <svg class="h-4 w-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" aria-hidden="true">
                <path d="M6 6l12 12M6 18L18 6" stroke-linecap="round"/>
              </svg>
            </button>
          {/if}
        </div>
      {/if}
      <div class="min-h-0 flex-1 overflow-y-auto overscroll-contain p-4 sm:p-5">
        <slot />
      </div>
      {#if $$slots.footer}
        <div class="flex shrink-0 flex-wrap justify-end gap-2 border-t border-edge bg-surface-200 px-4 py-3 pb-safe sm:px-5">
          <slot name="footer" />
        </div>
      {/if}
    </div>
  </div>
{/if}
