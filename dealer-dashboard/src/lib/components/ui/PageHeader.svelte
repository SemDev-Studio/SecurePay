<script lang="ts">
  export let title: string;
  export let subtitle: string = '';
  export let eyebrow: string = '';
</script>

<header class="mb-5 flex flex-wrap items-end justify-between gap-x-6 gap-y-4 sm:mb-6">
  <div class="min-w-0 flex-1 basis-[18rem]">
    {#if eyebrow}
      <p class="section-title mb-1.5 truncate" title={eyebrow}>{eyebrow}</p>
    {/if}
    <h1 class="break-words text-2xl font-semibold tracking-tight text-ink-primary md:text-3xl">{title}</h1>
    {#if subtitle}
      <p class="mt-1.5 max-w-2xl text-pretty break-words text-sm text-ink-secondary">{subtitle}</p>
    {/if}
  </div>
  {#if $$slots.actions}
    <div class="flex max-w-full flex-wrap items-center gap-2 [&>*]:max-w-full">
      <slot name="actions" />
    </div>
  {/if}
</header>
