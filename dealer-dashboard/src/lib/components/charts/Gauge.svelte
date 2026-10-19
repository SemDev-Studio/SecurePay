<script lang="ts">
  export let percent = 0;
  export let size = 220;
  export let stroke = 18;
  export let label = 'Portfolio Health';
  export let color = '#10B981';
  export let caption = '';

  $: clamped = Math.max(0, Math.min(100, percent));
  $: radius = (size - stroke) / 2;
  $: circumference = Math.PI * radius;
  $: offset = circumference - (clamped / 100) * circumference;
  $: gradId = color.replace(/[^a-zA-Z0-9]/g, '');
</script>

<div class="flex w-full min-w-0 flex-col items-center">
  <div class="relative" style="width: {size}px; max-width: 100%; aspect-ratio: {size} / {size / 2 + stroke};">
    <svg
      viewBox="0 0 {size} {size / 2 + stroke}"
      class="block h-full w-full"
      role="img"
      aria-label="{label}: {clamped.toFixed(0)}%"
    >
      <defs>
        <linearGradient id="gauge-grad-{gradId}" x1="0" y1="0" x2="1" y2="0">
          <stop offset="0%" stop-color={color} stop-opacity="0.6" />
          <stop offset="100%" stop-color={color} stop-opacity="1" />
        </linearGradient>
      </defs>
      <path
        d="M{stroke / 2},{size / 2} A{radius},{radius} 0 0 1 {size - stroke / 2},{size / 2}"
        fill="none"
        stroke="var(--progress-track)"
        stroke-width={stroke}
        stroke-linecap="round"
      />
      <path
        d="M{stroke / 2},{size / 2} A{radius},{radius} 0 0 1 {size - stroke / 2},{size / 2}"
        fill="none"
        stroke="url(#gauge-grad-{gradId})"
        stroke-width={stroke}
        stroke-linecap="round"
        stroke-dasharray={circumference}
        stroke-dashoffset={offset}
        style="transition: stroke-dashoffset 1.1s cubic-bezier(0.4, 0, 0.2, 1);"
      />
    </svg>
    <!-- Only the number sits inside the arc; label + caption go below so they
         can never collide with the stroke when the gauge scales down. -->
    <div class="absolute inset-x-0 bottom-0 flex justify-center">
      <span class="text-3xl font-semibold leading-none tabular-nums text-ink-primary sm:text-4xl">
        {clamped.toFixed(0)}<span class="text-lg text-ink-secondary sm:text-xl">%</span>
      </span>
    </div>
  </div>
  <span class="mt-2 text-xs font-medium text-ink-secondary">{label}</span>
  {#if caption}
    <span class="mt-1 text-center text-2xs text-ink-muted">{caption}</span>
  {/if}
</div>
