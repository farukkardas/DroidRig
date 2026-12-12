package com.droidrig.app.artifacts

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import com.droidrig.core.model.*
import javax.inject.Inject
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*

/** Render bounded geometry only. No document scripts, external URLs or arbitrary SVG markup. */
class IllustrationTool @Inject constructor(
    private val files: ArtifactFiles,
    private val dispatchers: AppDispatchers,
    private val json: Json,
) : UnprivilegedTool {
    override val definition = ToolDefinition(
        name = "draw_illustration",
        description = """Draw and attach a PNG locally. Use for original illustrations, icons, logos, charts and diagrams.
            |Design the geometry yourself on a transparent 1024 x 1024 canvas. Supply layers back to front.
            |Each layer has color (#RRGGBB or #AARRGGBB) and a path using absolute M x y, L x y,
            |C x1 y1 x2 y2 x y, Q x1 y1 x y, Z with spaces between all tokens. Repeat the command each time.
            |Paths fill by default. Set stroke to a positive width for a line instead.
            |For a centered label use text, x, y (baseline), size instead of path. Up to 160 layers.
            |Drawings are not photographs. Do not send SVG markup.""".trimMargin(),
        parametersSchema = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("title") { put("type", "string") }
                putJsonObject("layers") {
                    put("type", "array")
                    putJsonObject("items") {
                        put("type", "object")
                        putJsonObject("properties") {
                            listOf("color", "path", "text").forEach { putJsonObject(it) { put("type", "string") } }
                            listOf("stroke", "x", "y", "size").forEach { putJsonObject(it) { put("type", "number") } }
                        }
                        putJsonArray("required") { add("color") }
                    }
                }
            }
            putJsonArray("required") { add("title"); add("layers") }
        },
    )

    override fun inspectCommandSummary(argumentsJson: String) = "PNG · 1024 × 1024"
    override fun assessBaseRisk(argumentsJson: String) = RiskAssessment(
        RiskTier.TIER_1_MUTATING, listOf("Create a private drawing on this device."), inspectCommandSummary(argumentsJson),
    )

    override suspend fun execute(argumentsJson: String): ToolExecutionOutput = withContext(dispatchers.default) {
        require(argumentsJson.length <= 64000) { "Use fewer layers." }
        val input = json.parseToJsonElement(argumentsJson).jsonObject
        val title = input["title"]?.jsonPrimitive?.content.orEmpty()
        val layers = input["layers"]?.jsonArray ?: error("Provide drawing layers.")
        require(title.length in 1..120 && layers.size in 1..160) { "Provide a short title and 1 to 160 layers." }
        val bitmap = Bitmap.createBitmap(1024, 1024, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            for (layer in layers) {
                currentCoroutineContext().ensureActive()
                draw(canvas, layer.jsonObject)
            }
            val file = files.saveImage(title, bitmap)
            ToolExecutionOutput("PNG illustration attached in chat. The user can save it from the image card.", artifact = file)
        } finally {
            bitmap.recycle()
        }
    }

    private fun draw(canvas: Canvas, layer: JsonObject) {
        fun number(key: String, fallback: Float): Float =
            layer[key]?.jsonPrimitive?.float?.also { require(it in -4096f..4096f) } ?: fallback
        val hex = layer["color"]?.jsonPrimitive?.content.orEmpty()
        require(hex.matches(Regex("#(?:[a-fA-F0-9]{6}|[a-fA-F0-9]{8})"))) { "Use a hex color." }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor(hex) }
        val label = layer["text"]?.jsonPrimitive?.content
        if (!label.isNullOrBlank()) {
            paint.textAlign = Paint.Align.CENTER
            paint.textSize = number("size", 36f).coerceIn(8f, 256f)
            canvas.drawText(label.takeSafe(200), number("x", 512f), number("y", 512f), paint)
            return
        }
        val width = number("stroke", 0f)
        if (width > 0f) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = width.coerceAtMost(256f)
            paint.strokeJoin = Paint.Join.ROUND
            paint.strokeCap = Paint.Cap.ROUND
        }
        val path = Path()
        val data = layer["path"]?.jsonPrimitive?.content.orEmpty()
        val tokens = Regex("[MLCQZ]|-?(?:[0-9]+(?:[.][0-9]*)?|[.][0-9]+)|[^,\\s]").findAll(data).map { it.value }.iterator()
        fun coordinate() = if (tokens.hasNext()) tokens.next().toFloatOrNull()?.takeIf { it in -4096f..4096f }
            ?: error("Invalid path coordinate.") else error("Missing path coordinate.")
        while (tokens.hasNext()) {
            when (tokens.next()) {
                "M" -> path.moveTo(coordinate(), coordinate())
                "L" -> path.lineTo(coordinate(), coordinate())
                "C" -> path.cubicTo(coordinate(), coordinate(), coordinate(), coordinate(), coordinate(), coordinate())
                "Q" -> path.quadTo(coordinate(), coordinate(), coordinate(), coordinate())
                "Z" -> path.close()
                else -> error("Use only absolute M, L, C, Q and Z commands.")
            }
        }
        require(!path.isEmpty) { "Provide a path or text." }
        canvas.drawPath(path, paint)
    }
}
