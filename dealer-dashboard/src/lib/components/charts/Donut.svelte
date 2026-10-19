<script lang="ts">
  export let segments: { value: number; color: string; label?: string }[] = [];
  export let size = 200;
  export let stroke = 22;
  export let gap = 2;
  export let centerTitle: string = '';
  export let centerSubtitle: string = '';
  export let showLegend = true;
  export let legendValues = false;

  $: total = segments.reduce((sum, s) => sum + Math.max(0, s.value), 0) || 1;
  $: radius = (size - stroke) / 2;
  $: circumference = 2 * Math.PI * radius;
  $: itemGap = (gap / 360) * circumference;

  type Arc = {
    color: string;
    length: number;
    offset: number;
    label?: string;
    value: number;
  };

  let arcs: Arc[] = [];
  let prevOffset = 0;
  $: {
    arcs = [];
    prevOffset = 0;
    for (const seg of segments) {
      const length = (Math.max(0, seg.value) / total) * circumference;
      const offset = prevOffset;
      arcs.push({
        color: seg.color,
        length: Math.max(0, length - itemGap),
        offset,
        label: seg.label,
        value: seg.value
      });
      prevOffset += length;
    }
  }

  // Shrink the centre label for long values (e.g. "GH₵ 12,345.00") so it stays inside the ring.
  $: titleSize = centerTitle.length > 11 ? 'text-sm' : centerTitle.length > 7 ? 'text-lg' : 'text-2xl';
</script>

<div class="flex min-w-0 flex-wrap items-center justify-center gap-x-6 gap-y-4">
  <div class="relative shrink-0" style="width: {size}px; max-width: 100%; aspect-ratio: 1 / 1;">
    <svg
      viewBox="0 0 {size} {size}"
      class="block h-full w-full -rotate-90"
      role="img"
      aria-label="Donut chart"
    >
      <circle
        cx={size / 2}
        cy={size / 2}
        r={radius}
        fill="none"
        stroke="var(--progress-track)"
        stroke-width={stroke}
      />
      {#each arcs as arc, i (i)}
        <circle
          cx={size / 2}
          cy={size / 2}
          r={radius}
          fill="none"
          stroke={arc.color}
          stroke-width={stroke}
          stroke-dasharray="{arc.length} {circumference - arc.length}"
          stroke-dashoffset={-arc.offset}
          stroke-linecap="butt"
          class="transition-all duration-700 ease-out"
        >
          {#if arc.label}<title>{arc.label}: {((Math.max(0, arc.value) / total) * 100).toFixed(0)}%</title>{/if}
        </circle>
      {/each}
    </svg>
    {#if centerTitle || centerSubtitle}
      <div
        class="pointer-events-none absolute inset-0 flex flex-col items-center justify-center text-center"
        style="padding: 0 {stroke + 8}px;"
      >
        {#if centerTitle}
          <span class="block max-w-full truncate font-semibold leading-tight text-ink-primary tabular-nums {titleSize}" title={centerTitle}>{centerTitle}</span>
        {/if}
        {#if centerSubtitle}
          <span class="mt-0.5 block max-w-full truncate text-xs text-ink-secondary">{centerSubtitle}</span>
        {/if}
      </div>
    {/if}
  </div>

  {#if showLegend}
    <ul class="flex min-w-[8.5rem] max-w-[16rem] flex-1 flex-col gap-2 text-sm">
      {#each segments as seg, i (i)}
        {#if seg.label !== undefined}
          <li class="flex min-w-0 items-center gap-2.5">
            <span
              class="h-2.5 w-2.5 shrink-0 rounded-full"
              style="background: {seg.color};"
              aria-hidden="true"
            ></span>
            <span class="min-w-0 flex-1 truncate text-ink-secondary" title={seg.label}>{seg.label}</span>
            {#if legendValues}
              <span class="shrink-0 pl-2 font-medium text-ink-primary tabular-nums">
                {((seg.value / total) * 100).toFixed(0)}%
              </span>
            {/if}
          </li>
        {/if}
      {/each}
    </ul>
  {/if}
</div>
