package com.keonyrus.tupovision

import android.graphics.Bitmap
import java.io.ByteArrayOutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/** Experimental MJPEG server: OBS Studio can add it as a Media Source. */
object StreamServer {
  @Volatile var running = false
    private set
  private var server: ServerSocket? = null

  fun url(): String {
    val ip =
        runCatching {
              NetworkInterface.getNetworkInterfaces().toList()
                  .flatMap { it.inetAddresses.toList() }
                  .filterIsInstance<Inet4Address>()
                  .firstOrNull { !it.isLoopbackAddress }
                  ?.hostAddress
            }
            .getOrNull() ?: "127.0.0.1"
    return "http://$ip:8080/stream.mjpg"
  }

  fun start(frameProvider: () -> Bitmap?) {
    if (running) return
    running = true
    thread(isDaemon = true) {
      try {
        server = ServerSocket(8080)
        Engine.log("MJPEG stream at ${url()}")
        while (running) {
          val client = server?.accept() ?: break
          thread(isDaemon = true) { serve(client, frameProvider) }
        }
      } catch (e: Exception) {
        if (running) Engine.log("MJPEG server error: ${e.message}")
      }
    }
  }

  fun stop() {
    running = false
    runCatching { server?.close() }
    server = null
  }

  private fun serve(client: Socket, frameProvider: () -> Bitmap?) {
    try {
      client.getInputStream().bufferedReader().readLine()
      val out = client.getOutputStream()
      out.write(
          ("HTTP/1.1 200 OK\r\nContent-Type: multipart/x-mixed-replace; boundary=frame\r\n" +
                  "Cache-Control: no-cache\r\n\r\n")
              .toByteArray())
      while (running && !client.isClosed) {
        val bitmap = frameProvider()
        if (bitmap == null) {
          Thread.sleep(200)
          continue
        }
        val jpeg = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 80, jpeg)
        val bytes = jpeg.toByteArray()
        out.write(
            ("--frame\r\nContent-Type: image/jpeg\r\nContent-Length: ${bytes.size}\r\n\r\n")
                .toByteArray())
        out.write(bytes)
        out.write("\r\n".toByteArray())
        out.flush()
        Thread.sleep(100)
      }
    } catch (_: Exception) {
    } finally {
      runCatching { client.close() }
    }
  }
}
