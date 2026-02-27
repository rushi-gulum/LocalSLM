package com.localslm.data

import android.content.Context
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ChatExporter(private val context: Context) {

    private val exportDir: File
        get() {
            val dir = File(context.cacheDir, "exports")
            if (!dir.exists()) dir.mkdirs()
            return dir
        }

    private val dateFormat = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US)
    private val readableDate = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

    fun exportToTxt(messages: List<ChatMessage>, modelName: String): File? {
        return try {
            val file = File(exportDir, "chat_${dateFormat.format(Date())}.txt")
            file.bufferedWriter().use { writer ->
                writer.appendLine("LocalSLM Chat Export")
                writer.appendLine("Model: $modelName")
                writer.appendLine("Date: ${readableDate.format(Date())}")
                writer.appendLine("Messages: ${messages.size}")
                writer.appendLine("=".repeat(50))
                writer.appendLine()

                for (msg in messages) {
                    val role = if (msg.role == "USER") "You" else "Assistant"
                    val time = readableDate.format(Date(msg.timestamp))
                    writer.appendLine("[$time] $role:")
                    writer.appendLine(msg.content)
                    writer.appendLine()
                }
            }
            file
        } catch (e: Exception) {
            null
        }
    }

    fun exportToJson(messages: List<ChatMessage>, modelName: String): File? {
        return try {
            val file = File(exportDir, "chat_${dateFormat.format(Date())}.json")
            val json = JSONObject().apply {
                put("model", modelName)
                put("exportDate", readableDate.format(Date()))
                put("messageCount", messages.size)
                put("messages", JSONArray().apply {
                    for (msg in messages) {
                        put(JSONObject().apply {
                            put("role", msg.role)
                            put("content", msg.content)
                            put("timestamp", msg.timestamp)
                        })
                    }
                })
            }
            file.writeText(json.toString(2))
            file
        } catch (e: Exception) {
            null
        }
    }

    fun exportToPdf(messages: List<ChatMessage>, modelName: String): File? {
        return try {
            val file = File(exportDir, "chat_${dateFormat.format(Date())}.pdf")
            val document = PdfDocument()
            val paint = Paint().apply { textSize = 12f; isAntiAlias = true }
            val titlePaint = Paint().apply { textSize = 16f; isFakeBoldText = true; isAntiAlias = true }

            val pageWidth = 595 // A4 width in points
            val pageHeight = 842 // A4 height in points
            val margin = 50f
            val lineHeight = 18f
            val maxTextWidth = pageWidth - 2 * margin.toInt()

            var pageNumber = 1
            var pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create()
            var page = document.startPage(pageInfo)
            var canvas = page.canvas
            var y = margin + 20f

            // Title
            canvas.drawText("LocalSLM Chat Export", margin, y, titlePaint)
            y += lineHeight * 1.5f
            canvas.drawText("Model: $modelName", margin, y, paint)
            y += lineHeight
            canvas.drawText("Date: ${readableDate.format(Date())}", margin, y, paint)
            y += lineHeight * 2

            for (msg in messages) {
                val role = if (msg.role == "USER") "You" else "Assistant"
                val header = "$role:"
                val lines = wrapText(msg.content, paint, maxTextWidth.toFloat())

                // Check if we need a new page
                val neededHeight = (lines.size + 2) * lineHeight
                if (y + neededHeight > pageHeight - margin) {
                    document.finishPage(page)
                    pageNumber++
                    pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create()
                    page = document.startPage(pageInfo)
                    canvas = page.canvas
                    y = margin
                }

                val boldPaint = Paint(paint).apply { isFakeBoldText = true }
                canvas.drawText(header, margin, y, boldPaint)
                y += lineHeight

                for (line in lines) {
                    if (y > pageHeight - margin) {
                        document.finishPage(page)
                        pageNumber++
                        pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create()
                        page = document.startPage(pageInfo)
                        canvas = page.canvas
                        y = margin
                    }
                    canvas.drawText(line, margin, y, paint)
                    y += lineHeight
                }
                y += lineHeight
            }

            document.finishPage(page)
            FileOutputStream(file).use { document.writeTo(it) }
            document.close()
            file
        } catch (e: Exception) {
            null
        }
    }

    private fun wrapText(text: String, paint: Paint, maxWidth: Float): List<String> {
        val lines = mutableListOf<String>()
        for (paragraph in text.split("\n")) {
            if (paragraph.isBlank()) {
                lines.add("")
                continue
            }
            val words = paragraph.split(" ")
            var currentLine = ""
            for (word in words) {
                val testLine = if (currentLine.isEmpty()) word else "$currentLine $word"
                if (paint.measureText(testLine) <= maxWidth) {
                    currentLine = testLine
                } else {
                    if (currentLine.isNotEmpty()) lines.add(currentLine)
                    currentLine = word
                }
            }
            if (currentLine.isNotEmpty()) lines.add(currentLine)
        }
        return lines
    }

}
