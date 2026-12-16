package calcwin.graph

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Stateless samplers for point, line, histogram and box-plot workspace items. */
internal object GraphDataSampler {

    fun samplePoint(item: GraphItem): PointPlot {
        if (!item.x.isFinite() || !item.y.isFinite()) {
            return PointPlot(item.id, item.displayName(), item.color, item.x, item.y, error = "Point coordinates must be numbers")
        }
        return PointPlot(item.id, item.displayName(), item.color, item.x, item.y)
    }

    fun samplePoints(item: GraphItem): ScatterPlot {
        val n = max(item.xValues.size, item.yValues.size)
        if (n == 0) return ScatterPlot(item.id, item.displayName(), item.color, error = "Enter x and y values separated by ';'")
        val pts = ArrayList<PlotPoint>(n)
        for (i in 0 until n) {
            val x = item.xValues.getOrElse(i) { i.toDouble() }
            val y = item.yValues.getOrElse(i) { 0.0 }
            if (x.isFinite() && y.isFinite()) pts += PlotPoint(x, y)
        }
        if (pts.isEmpty()) return ScatterPlot(item.id, item.displayName(), item.color, error = "No numeric data points")
        return ScatterPlot(
            itemId = item.id,
            name = item.displayName(),
            color = item.color,
            points = pts,
            connected = item.connected,
            showPoints = item.showPoints,
            xPrefix = item.xPrefix,
            yPrefix = item.yPrefix,
            plotStart = item.plotStart,
            plotStep = item.plotStep,
        )
    }

    fun sampleLine(item: GraphItem, viewport: GraphViewport): LinePlot {
        if (!item.slope.isFinite() || !item.yIntersect.isFinite()) {
            return LinePlot(item.id, item.displayName(), item.color, item.slope, item.yIntersect, error = "Slope and intercept must be numbers")
        }
        return LinePlot(item.id, item.displayName(), item.color, item.slope, item.yIntersect)
    }

    fun sampleHistogram(item: GraphItem): HistogramPlot {
        val data = expandData(item.values, item.freqs)
        if (data.isEmpty()) return HistogramPlot(item.id, item.displayName(), item.color, error = "Enter values separated by ';'")
        val scale = if (item.scale.isFinite() && item.scale > 0.0) item.scale else 1.0
        val bars = buildHistogram(data, scale)
        return HistogramPlot(item.id, item.displayName(), item.color, bars, scale)
    }

    fun sampleBoxplot(item: GraphItem): BoxPlotPlot {
        val data = expandData(item.values, item.freqs)
        if (data.isEmpty()) return BoxPlotPlot(item.id, item.displayName(), item.color, error = "Enter values separated by ';'")
        val stats = boxStats(data) ?: return BoxPlotPlot(item.id, item.displayName(), item.color, error = "Could not compute box plot statistics")
        var bottom = item.bottomY ?: -0.9
        var top = item.topY ?: 0.9
        if (!bottom.isFinite() || !top.isFinite()) { bottom = -0.9; top = 0.9 }
        if (top <= bottom) {
            val c = (top + bottom) / 2.0
            bottom = c - 0.45
            top = c + 0.45
        }
        return BoxPlotPlot(item.id, item.displayName(), item.color, stats, bottom, top)
    }

    private const val MAX_EXPANDED_DATA = 20_000

    fun expandData(values: List<Double>, freqs: List<Double>): List<Double> {
        val out = ArrayList<Double>()
        if (values.isEmpty()) return out
        if (freqs.isEmpty()) {
            for (v in values) if (v.isFinite()) out += v
            return out
        }
        for (i in values.indices) {
            val v = values[i]
            if (!v.isFinite()) continue
            val f = freqs.getOrElse(i) { 1.0 }
            val count = if (f.isFinite()) f.roundToInt().coerceIn(0, 5000) else 1
            repeat(count) {
                if (out.size < MAX_EXPANDED_DATA) out += v
            }
            if (out.size >= MAX_EXPANDED_DATA) break
        }
        return out
    }

    fun buildHistogram(data: List<Double>, scale: Double): List<HistogramBar> {
        val n = data.size
        var lo = data.minOrNull() ?: return emptyList()
        var hi = data.maxOrNull() ?: return emptyList()
        if (lo == hi) {
            lo -= 0.5
            hi += 0.5
        }
        val binCount = ceil(sqrt(n.toDouble())).toInt().coerceIn(1, 12)
        val width = (hi - lo) / binCount
        val counts = IntArray(binCount)
        for (v in data) {
            val idx = floor((v - lo) / width).toInt().coerceIn(0, binCount - 1)
            counts[idx]++
        }
        val bars = ArrayList<HistogramBar>(binCount)
        for (i in 0 until binCount) {
            val x0 = lo + i * width
            val x1 = x0 + width
            bars += HistogramBar(x0, x1, 0.0, counts[i] * scale, counts[i].toDouble())
        }
        return bars
    }

    fun boxStats(data: List<Double>): BoxPlotStats? {
        if (data.isEmpty()) return null
        val sorted = data.sorted()
        val n = sorted.size
        fun median(list: List<Double>): Double {
            if (list.isEmpty()) return Double.NaN
            val m = list.size
            return if (m % 2 == 1) list[m / 2] else (list[m / 2 - 1] + list[m / 2]) / 2.0
        }
        val median = median(sorted)
        val lowerHalf = sorted.subList(0, n / 2)
        val upperStart = if (n % 2 == 1) n / 2 + 1 else n / 2
        val upperHalf = sorted.subList(upperStart, n)
        val q1 = median(lowerHalf)
        val q3 = median(upperHalf)
        val iqr = q3 - q1
        val minV = sorted.first()
        val maxV = sorted.last()
        val whiskerLow: Double
        val whiskerHigh: Double
        val outliers: List<Double>
        if (iqr <= 1e-12) {
            whiskerLow = minV
            whiskerHigh = maxV
            outliers = emptyList()
        } else {
            val lowFence = q1 - 1.5 * iqr
            val highFence = q3 + 1.5 * iqr
            whiskerLow = sorted.firstOrNull { it >= lowFence } ?: minV
            whiskerHigh = sorted.lastOrNull { it <= highFence } ?: maxV
            outliers = sorted.filter { it < lowFence - 1e-12 || it > highFence + 1e-12 }
        }
        return BoxPlotStats(
            count = n,
            min = minV,
            q1 = q1,
            median = median,
            q3 = q3,
            max = maxV,
            whiskerLow = whiskerLow,
            whiskerHigh = whiskerHigh,
            outliers = outliers,
            mean = sorted.sum() / n,
            iqr = iqr,
        )
    }

}
