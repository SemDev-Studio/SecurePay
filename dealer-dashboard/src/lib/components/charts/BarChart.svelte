<script lang="ts">
  export let values: { label: string; value: number; color?: string; highlight?: boolean }[] = [];
  export let height = 220;
  export let barRadius = 6;
  export let yTicks = 4;
  export let formatY: (n: number) => string = (n) => n.toString();
  export let yMax: number | 'auto' = 'auto';
  export let color = '#10B981';
  export let showValues = false;
  export let xLabelRotation: number = 0;

  // Drawn in real pixels against the measured container width (no stretched
  // viewBox), so labels keep their proportions and are thinned when crowded.
  let width = 0;
  const uid = Math.random().toString(36).slice(2, 8);

  $: max = yMax === 'auto' ? Math.max(1, ...values.map((v) => v.value)) : Math.max(1, yMax);
  $: tickCount = Math.max(1, yTicks);
  $: ticks = Array.from({ length: tickCount + 1 }, (_, i) => (max / tickCount) * i);
  $: tickLabels = ticks.map((t) => formatY(t));
  $: longestTick = tickLabels.reduce((m, l) => Math.max(m, l.length), 1);
  $: longestLabel = values.reduce((m, v) => Math.max(m, v.label.length), 1);

  $: chartW = Math.max(width, 160);
  $: rotated = xLabelRotation !== 0;
  $: padding = {
    top: showValues ? 20 : 12,
    right: 8,
    bottom: rotated ? Math.min(64, 18 + longestLabel * 4.2) : 26,
    left: Math.min(72, 10 + longestTick * 6.5)
  };
  $: innerW = Math.max(1, chartW - padding.left - padding.right);
  $: innerH = Math.max(1, height - padding.top - padding.bottom);
  $: slot = values.length > 0 ? innerW / values.length : 0;
  $: barWidth = Math.max(2, Math.min(slot * 0.6, 44));
  $: radius = Math.min(barRadius / 2, barWidth / 2);

  // Label thinning: horizontal labels need ~52px each, rotated ones ~18px.
  $: labelSpace = rotated ? 18 : 52;
  $: labelEvery = slot > 0 ? Math.max(1, Math.ceil(labelSpace / slot)) : 1;
  // Value labels above bars only when there is room for them.
  $: valuesFit = showValues && slot >= 34;

  function valueToY(v: number, m: number, top: number, ih: number): number {
    return top + ih - (Math.max(0, v) / m) * ih;
  }
</script>

<div class="relative w-full min-w-0" style="height: {height}px;" bind:clientWidth={width}>
  <svg
    width={chartW}
    {height}
    viewBox="0 0 {chartW} {height}"
    class="block max-w-full overflow-visible"
    role="img"
    aria-label="Bar chart"
  >
    <defs>
      <linearGradient id="bar-grad-{uid}" x1="0" y1="0" x2="0" y2="1">
        <stop offset="0%" stop-color={color} stop-opacity="1" />
        <stop offset="100%" stop-color={color} stop-opacity="0.45" />
      </linearGradient>
    </defs>

    {#each ticks as t, i (i)}
      {@const y = valueToY(t, max, padding.top, innerH)}
      <line
        x1={padding.left}
        x2={chartW - padding.right}
        y1={y}
        y2={y}
        stroke="var(--border-default)"
        stroke-dasharray="3 4"
      />
      <text
        x={padding.left - 8}
        y={y}
        dy="0.32em"
        text-anchor="end"
        font-size="10.5"
        fill="var(--text-muted)"
      >
        {tickLabels[i]}
      </text>
    {/each}

    {#each values as v, i (i)}
      {@const cx = padding.left + i * slot + slot / 2}
      {@const x = cx - barWidth / 2}
      {@const y = valueToY(v.value, max, padding.top, innerH)}
      {@const h = Math.max(0, padding.top + innerH - y)}
      {@const barColor = v.color ?? color}
      {@const labelY = height - padding.bottom + 14}
      <g>
        <rect
          {x}
          {y}
          width={barWidth}
          height={h}
          rx={radius}
          ry={radius}
          fill={v.highlight ? barColor : `url(#bar-grad-${uid})`}
          opacity={v.highlight ? 1 : 0.95}
        >
          <title>{v.label}: {formatY(v.value)}</title>
        </rect>
        {#if valuesFit}
          <text
            x={cx}
            y={y - 5}
            text-anchor="middle"
            font-size="10"
            fill={barColor}
            font-weight="600"
          >
            {formatY(v.value)}
          </text>
        {/if}
        {#if (values.length - 1 - i) % labelEvery === 0}
          <text
            x={cx}
            y={labelY}
            text-anchor={rotated ? 'end' : 'middle'}
            font-size="10.5"
            fill="var(--text-secondary)"
            transform={rotated ? `rotate(${xLabelRotation} ${cx} ${labelY})` : undefined}
          >
            {v.label}
          </text>
        {/if}
      </g>
    {/each}
  </svg>
</div>
