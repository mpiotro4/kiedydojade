// The titles of a hand-drawn chart's two axes. `plot`: the plot's edges inside the SVG.

export interface Plot { left: number; right: number; top: number; bottom: number }

export const AxisTitles = ({ x, y, plot, height }: { x: string; y: string; plot: Plot; height: number }) => (
  <g class="axis-title">
    <text transform={`translate(10 ${(plot.top + plot.bottom) / 2}) rotate(-90)`} text-anchor="middle">{y}</text>
    <text x={(plot.left + plot.right) / 2} y={height - 3} text-anchor="middle">{x}</text>
  </g>
);
