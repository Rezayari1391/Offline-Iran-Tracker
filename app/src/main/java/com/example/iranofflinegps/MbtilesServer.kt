package com.example.iranofflinegps

import android.database.sqlite.SQLiteDatabase
import fi.iki.elonen.NanoHTTPD
import java.io.ByteArrayInputStream
import java.io.File

/** Serves vector PBF tiles from an imported MBTiles archive over loopback only. */
class MbtilesServer(private val archive: File, port: Int = 8765) : NanoHTTPD("127.0.0.1", port) {
    private val database: SQLiteDatabase = SQLiteDatabase.openDatabase(
        archive.absolutePath,
        null,
        SQLiteDatabase.OPEN_READONLY
    )

    override fun serve(session: IHTTPSession): Response {
        val parts = session.uri.trim('/').split('/')
        if (parts.size != 3 || !parts[0].matches(Regex("\\d+")) ||
            !parts[1].matches(Regex("\\d+")) || !parts[2].removeSuffix(".pbf").matches(Regex("\\d+"))) {
            return newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "Not found")
        }

        return try {
            val z = parts[0].toInt()
            val x = parts[1].toInt()
            val yXYZ = parts[2].removeSuffix(".pbf").toInt()
            if (z !in 0..22 || x < 0 || yXYZ < 0 || x >= (1 shl z) || yXYZ >= (1 shl z)) {
                return newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "Invalid tile")
            }
            // MBTiles convention is TMS (origin bottom-left); map renderers request XYZ.
            val yTms = (1 shl z) - 1 - yXYZ
            val cursor = database.rawQuery(
                "SELECT tile_data FROM tiles WHERE zoom_level=? AND tile_column=? AND tile_row=? LIMIT 1",
                arrayOf(z.toString(), x.toString(), yTms.toString())
            )
            val bytes = cursor.use {
                if (it.moveToFirst()) it.getBlob(0) else null
            } ?: return newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "Tile not found")

            val response = newFixedLengthResponse(
                Response.Status.OK,
                "application/x-protobuf",
                ByteArrayInputStream(bytes),
                bytes.size.toLong()
            )
            response.addHeader("Access-Control-Allow-Origin", "*")
            if (bytes.size >= 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte()) {
                response.addHeader("Content-Encoding", "gzip")
            }
            response
        } catch (_: Exception) {
            newFixedLengthResponse(Response.Status.INTERNAL_ERROR, "text/plain", "Tile read error")
        }
    }

    override fun stop() {
        super.stop()
        if (database.isOpen) database.close()
    }
}
