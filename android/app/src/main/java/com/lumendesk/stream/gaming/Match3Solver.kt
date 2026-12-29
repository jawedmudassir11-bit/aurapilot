package com.lumendesk.stream.gaming

import android.graphics.Bitmap
import android.graphics.Color
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

data class MatchMove(
    val r1: Int, val c1: Int,
    val r2: Int, val c2: Int,
    val score: Int,
    val reason: String,
    val fromNx: Float, val fromNy: Float,
    val toNx: Float, val toNy: Float
)

/**
 * Pure-math, ZERO-API Match-3 board solver (<5ms!) for Candy Crush, Royal Match, Bejeweled, etc.
 * Scores 5-in-a-row (Color Bomb) > L/T (Wrapped) > 4-in-a-row (Striped) > bottom cascade 3-match!
 */
object Match3Solver {
    /** Finds the highest-value valid adjacent swap on a grid of integer color buckets (-1 = empty/unknown). */
    fun solveGrid(
        grid: Array<IntArray>,
        leftNx: Float = 0.06f,
        topNx: Float = 0.24f,
        rightNx: Float = 0.94f,
        bottomNx: Float = 0.80f
    ): List<MatchMove> {
        val rows = grid.size
        if (rows == 0) return emptyList()
        val cols = grid[0].size
        if (cols == 0) return emptyList()

        val cellW = (rightNx - leftNx) / cols
        val cellH = (bottomNx - topNx) / rows
        val moves = mutableListOf<MatchMove>()

        fun evaluateSwap(r1: Int, c1: Int, r2: Int, c2: Int) {
            if (grid[r1][c1] < 0 || grid[r2][c2] < 0 || grid[r1][c1] == grid[r2][c2]) return
            // Swap in place
            val tmp = grid[r1][c1]; grid[r1][c1] = grid[r2][c2]; grid[r2][c2] = tmp
            val (bestLen, isLT, totalMatched) = measureMatches(grid)
            // Restore
            grid[r2][c2] = grid[r1][c1]; grid[r1][c1] = tmp
            if (bestLen < 3) return

            val reason: String
            val base: Int
            when {
                bestLen >= 5 -> { base = 1000; reason = "5-match (Color Bomb!)" }
                isLT -> { base = 750; reason = "L/T match (Wrapped!)" }
                bestLen == 4 -> { base = 500; reason = "4-match (Striped!)" }
                else -> { base = 200; reason = "3-match cascade" }
            }
            // Prefer lower-row matches to trigger gravity cascades + bigger multi-match clears
            val gravityBonus = maxOf(r1, r2) * 8
            val extraBonus = totalMatched * 15
            val fx = leftNx + (c1 + 0.5f) * cellW
            val fy = topNx + (r1 + 0.5f) * cellH
            val tx = leftNx + (c2 + 0.5f) * cellW
            val ty = topNx + (r2 + 0.5f) * cellH
            moves.add(MatchMove(r1, c1, r2, c2, base + gravityBonus + extraBonus, reason, fx, fy, tx, ty))
        }

        for (r in 0 until rows) {
            for (c in 0 until cols) {
                if (c + 1 < cols) evaluateSwap(r, c, r, c + 1)
                if (r + 1 < rows) evaluateSwap(r, c, r + 1, c)
            }
        }
        return moves.sortedByDescending { it.score }
    }

    /** Automatically detects the saturated Match-3 board bounding box across any screen aspect ratio! */
    fun autoDetectBounds(bitmap: Bitmap): FloatArray {
        if (bitmap.isRecycled) return floatArrayOf(0.05f, 0.24f, 0.95f, 0.78f)
        val fw = bitmap.width
        val fh = bitmap.height
        val step = maxOf(6, minOf(fw, fh) / 60)
        val hsv = FloatArray(3)
        val rowCounts = IntArray((fh + step - 1) / step)
        val colCounts = IntArray((fw + step - 1) / step)
        val px = IntArray(fw * fh)
        try { bitmap.getPixels(px, 0, fw, 0, 0, fw, fh) } catch (_: Throwable) { return floatArrayOf(0.05f, 0.24f, 0.95f, 0.78f) }
        for (y in 0 until fh step step) {
            val rowOff = y * fw
            for (x in 0 until fw step step) {
                Color.colorToHSV(px[rowOff + x], hsv)
                if (hsv[1] >= 0.36f && hsv[2] >= 0.32f) {
                    rowCounts[y / step]++
                    colCounts[x / step]++
                }
            }
        }
        val rowThresh = maxOf(3, (colCounts.size * 0.24f).toInt())
        val colThresh = maxOf(3, (rowCounts.size * 0.22f).toInt())
        val topIdx = rowCounts.indexOfFirst { it >= rowThresh }.takeIf { it >= 0 } ?: return floatArrayOf(0.05f, 0.24f, 0.95f, 0.78f)
        val botIdx = rowCounts.indexOfLast { it >= rowThresh }.takeIf { it > topIdx } ?: return floatArrayOf(0.05f, 0.24f, 0.95f, 0.78f)
        val leftIdx = colCounts.indexOfFirst { it >= colThresh }.takeIf { it >= 0 } ?: return floatArrayOf(0.05f, 0.24f, 0.95f, 0.78f)
        val rightIdx = colCounts.indexOfLast { it >= colThresh }.takeIf { it > leftIdx } ?: return floatArrayOf(0.05f, 0.24f, 0.95f, 0.78f)
        val l = (leftIdx * step.toFloat() / fw).coerceIn(0.01f, 0.30f)
        val t = (topIdx * step.toFloat() / fh).coerceIn(0.08f, 0.45f)
        val r = ((rightIdx + 1) * step.toFloat() / fw).coerceIn(0.70f, 0.99f)
        val b = ((botIdx + 1) * step.toFloat() / fh).coerceIn(0.55f, 0.95f)
        return floatArrayOf(l, t, r, b)
    }

    /** Samples an actual game screenshot into color buckets and returns the top ranked moves! */
    fun solveFromBitmap(
        bitmap: Bitmap,
        rows: Int = 9,
        cols: Int = 9,
        leftNx: Float = 0.05f,
        topNx: Float = 0.24f,
        rightNx: Float = 0.95f,
        bottomNx: Float = 0.78f,
        autoBounds: Boolean = true
    ): JSONObject {
        val bounds = if (autoBounds) autoDetectBounds(bitmap) else floatArrayOf(leftNx, topNx, rightNx, bottomNx)
        val bL = bounds[0]; val bT = bounds[1]; val bR = bounds[2]; val bB = bounds[3]
        val rCount = rows.coerceIn(4, 12)
        val cCount = cols.coerceIn(4, 12)
        val fw = bitmap.width
        val fh = bitmap.height
        val cellW = (bR - bL) * fw / cCount
        val cellH = (bB - bT) * fh / rCount
        val hsv = FloatArray(3)
        val grid = Array(rCount) { IntArray(cCount) { -1 } }

        for (r in 0 until rCount) {
            for (c in 0 until cCount) {
                val cx = (bL * fw + (c + 0.5f) * cellW).toInt().coerceIn(0, fw - 1)
                val cy = (bT * fh + (r + 0.5f) * cellH).toInt().coerceIn(0, fh - 1)
                val radius = maxOf(2, (minOf(cellW, cellH) * 0.14f).toInt())
                var sr = 0; var sg = 0; var sb = 0; var cnt = 0
                for (dy in -radius..radius step maxOf(1, radius / 2)) {
                    for (dx in -radius..radius step maxOf(1, radius / 2)) {
                        val px = bitmap.getPixel((cx + dx).coerceIn(0, fw - 1), (cy + dy).coerceIn(0, fh - 1))
                        sr += Color.red(px); sg += Color.green(px); sb += Color.blue(px); cnt++
                    }
                }
                Color.RGBToHSV(sr / cnt, sg / cnt, sb / cnt, hsv)
                grid[r][c] = classifyCandyHue(hsv[0], hsv[1], hsv[2])
            }
        }

        val ranked = solveGrid(grid, bL, bT, bR, bB)
        val arr = JSONArray()
        ranked.take(5).forEach { m ->
            arr.put(
                JSONObject()
                    .put("from_nx", m.fromNx)
                    .put("from_ny", m.fromNy)
                    .put("to_nx", m.toNx)
                    .put("to_ny", m.toNy)
                    .put("cell1", "${m.r1},${m.c1}")
                    .put("cell2", "${m.r2},${m.c2}")
                    .put("score", m.score)
                    .put("reason", m.reason)
            )
        }
        return JSONObject()
            .put("ok", ranked.isNotEmpty())
            .put("totalValidMoves", ranked.size)
            .put("bestMoves", arr)
    }

    /** Clusters hue/saturation into 6 crisp candy colors (red, orange, yellow, green, blue, purple). */
    private fun classifyCandyHue(h: Float, s: Float, v: Float): Int {
        if (v < 0.22f || s < 0.22f) return -1
        return when {
            h < 18f || h >= 338f -> 0 // red
            h < 44f -> 1 // orange
            h < 72f -> 2 // yellow
            h < 165f -> 3 // green
            h < 252f -> 4 // blue
            else -> 5 // purple/magenta
        }
    }

    private fun measureMatches(grid: Array<IntArray>): Triple<Int, Boolean, Int> {
        val rows = grid.size
        val cols = grid[0].size
        var maxRun = 0
        val matchedH = Array(rows) { BooleanArray(cols) }
        val matchedV = Array(rows) { BooleanArray(cols) }

        for (r in 0 until rows) {
            var c = 0
            while (c < cols) {
                val color = grid[r][c]
                if (color < 0) { c++; continue }
                var end = c + 1
                while (end < cols && grid[r][end] == color) end++
                val len = end - c
                if (len >= 3) {
                    if (len > maxRun) maxRun = len
                    for (k in c until end) matchedH[r][k] = true
                }
                c = end
            }
        }
        for (c in 0 until cols) {
            var r = 0
            while (r < rows) {
                val color = grid[r][c]
                if (color < 0) { r++; continue }
                var end = r + 1
                while (end < rows && grid[end][c] == color) end++
                val len = end - r
                if (len >= 3) {
                    if (len > maxRun) maxRun = len
                    for (k in r until end) matchedV[k][c] = true
                }
                r = end
            }
        }
        var isLT = false
        var total = 0
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                if (matchedH[r][c] || matchedV[r][c]) total++
                if (matchedH[r][c] && matchedV[r][c]) isLT = true
            }
        }
        return Triple(maxRun, isLT, total)
    }
}
