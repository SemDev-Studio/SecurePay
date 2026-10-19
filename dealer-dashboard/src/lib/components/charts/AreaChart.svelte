<script lang="ts">
  export let values: { label: string; value: number }[] = [];
  export let height = 180;
  export let color = '#10B981';
  /** Formats y-axis ticks and point tooltips. Defaults to a compact number (1.2k, 3.4M). */
  export let formatY: ((n: number) => string) | null = null;

  // The chart is drawn in real pixels (measured container width) instead of a
  // stretched 100×100 viewBox, so axis labels keep their shape and never overlap.
  let width = 0;

  function compact(n: number): string {
    const abs = Math.abs(n);
    if (abs >= 1_000_000) return `${(n / 1_000_000).toFixed(abs >= 10_000_000 ? 0 : 1)}M`;
    if (abs >= 1_000) return `${(n / 1_000).toFixed(abs >= 10_000 ? 0 : 1)}k`;
    return n.toFixed(0);
  }

  $: fmt = formatY ?? compact;
  $: nums = values.map((v) => v.value);
  $: max = Math.max(1, ...nums);
  $: min = Math.min(0, ...nums);
  $: range = max - min || 1;

  $: yTicks = Array.from({ length: 4 }, (_, i) => min + (range * (3 - i)) / 3);
  $: tickLabels = yTicks.map((t) => fmt(t));
  $: longestTick = tickLabels.reduce((m, l) => Math.max(m, l.length), 1);

  $: chartW = Math.max(width, 160);
  $: padding = { top: 12, right: 12, bottom: 26, left: Math.min(72, 10 + longestTick * 6.5) };
  $: innerW = Math.max(1, chartW - padding.left - padding.right);
  $: innerH = Math.max(1, height - padding.top - padding.bottom);
  $: stepX = values.length > 1 ? innerW / (values.length - 1) : 0;

  type Pt = { x: number; y: number };
  $: points = values.map(
    (v, i): Pt => ({
      x: padding.left + (values.length > 1 ? i * stepX : innerW / 2),
      y: padding.top + innerH - ((v.value - min) / range) * innerH
    })
  );

  $: linePath = points
    .map((p, i) => `${i === 0 ? 'M' : 'L'}${p.x.toFixed(2)},${p.y.toFixed(2)}`)
    .join(' ');
  $: areaPath = points.length > 1
    ? `${linePath} L${points[points.length - 1].x},${padding.top + innerH} L${points[0].x},${padding.top + innerH} Z`
    : '';

  // Thin x labels so each gets ~56px; anchor from the end so the latest day is always shown.
  $: maxLabels = Math.max(2, Math.floor(innerW / 56));
  $: labelEvery = Math.max(1, Math.ceil(values.length / maxLabels));
  $: gradId = `area-grad-${color.replace(/[^a-zA-Z0-9]/g, '')}`;
</script>

<div class="relative w-full min-w-0" style="height: {height}px;" bind:clientWidth={width}>
  {#if values.length === 0}
    <div class="flex h-full items-center justify-center rounded-lg border border-dashed border-edge text-sm text-ink-muted">
      No data yet
    </div>
  {:else}
    <svg
      width={chartW}
      {height}
      viewBox="0 0 {chartW} {height}"
      class="block max-w-full overflow-visible"
      role="img"
      aria-label="Area chart"
    >
      <defs>
        <linearGradient id={gradId} x1="0" y1="0" x2="0" y2="1">
          <stop offset="0%" stop-color={color} stop-opacity="0.35" />
          <stop offset="100%" stop-color={color} stop-opacity="0" />
        </linearGradient>
      </defs>

      {#each yTicks as _t, i (i)}
        {@const y = padding.top + (i / 3) * innerH}
        <line
          x1={padding.left}
          x2={chartW - padding.right}
          y1={y}
          y2={y}
          stroke="var(--border-default)"
          stroke-dasharray="3 4"
        />
        <text x={padding.left - 8} y={y} dy="0.32em" text-anchor="end" font-size="10.5" fill="var(--text-muted)" class="tabular-nums">
          {tickLabels[i]}
        </text>
      {/each}

      {#if areaPath}
        <path d={areaPath} fill="url(#{gradId})" />
      {/if}
      {#if linePath}
        <path
          d={linePath}
          fill="none"
          stroke={color}
          stroke-width="2"
          stroke-linecap="round"
          stroke-linejoin="round"
        />
      {/if}
      {#each points as p, i (i)}
        <circle cx={p.x} cy={p.y} r={values.length > 31 ? 0 : 2.75} fill={color} stroke="var(--bg-surface-200)" stroke-width="1.5">
          <title>{values[i]?.label}: {fmt(values[i]?.value ?? 0)}</title>
        </circle>
      {/each}
      {#each values as v, i (i)}
        {#if (values.length - 1 - i) % labelEvery === 0}
          <text
            x={points[i]?.x ?? 0}
            y={height - 8}
            text-anchor={values.length > 1 && i === values.length - 1 ? 'end' : values.length > 1 && i === 0 ? 'start' : 'middle'}
            font-size="10.5"
            fill="var(--text-secondary)"
          >
            {v.label}
          </text>
        {/if}
      {/each}
    </svg>
  {/if}
</div>
