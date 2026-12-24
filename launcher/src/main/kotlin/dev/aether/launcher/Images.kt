package dev.aether.launcher

import java.awt.Image
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import javax.imageio.ImageIO
import javax.swing.SwingUtilities

/**
 * A picture that never changes. Compose hands pictures to Skia anew on every draw, and one that could still change is
 * copied to the video card each time: three megabytes a frame for a picture the size of the window.
 */
fun BufferedImage.toPicture(): ImageBitmap = toComposeImageBitmap().apply { asSkiaBitmap().setImmutable() }

/** Pictures from the web (icons, screenshots): loaded in the background, scaled once, kept in memory. */
object Images {
	/** image is null when the picture couldn't be loaded; width and height are the original's. */
	class Entry(val image: ImageBitmap?, val width: Int, val height: Int)

	/** Least recently used first. Screenshots are megabytes each, so the cache is kept under a budget. */
	private val cache: MutableMap<String, Entry> = Collections.synchronizedMap(LinkedHashMap(64, 0.75f, true))
	private const val BUDGET = 160L shl 20
	private var used = 0L
	private val loading: MutableSet<String> = ConcurrentHashMap.newKeySet()
	private val pool = Executors.newFixedThreadPool(4) { Thread(it, "aether-images").apply { isDaemon = true } }

	private val Entry.bytes: Long get() = image?.let { 4L * it.width * it.height } ?: 0

	private fun remember(key: String, entry: Entry) = synchronized(cache) {
		used += entry.bytes - (cache.put(key, entry)?.bytes ?: 0)
		val oldest = cache.entries.iterator()
		while (used > BUDGET && oldest.hasNext()) {
			val next = oldest.next()
			if (next.key == key) continue
			used -= next.value.bytes
			oldest.remove()
		}
	}

	/** The picture scaled to cover a w x h box, or null while it is still loading; ready runs when it arrives. */
	fun get(url: String?, w: Int, h: Int, ready: () -> Unit): Entry? {
		if (url.isNullOrEmpty()) return null
		val key = "$url@${w}x$h"
		cache[key]?.let { return it }
		if (loading.add(key)) pool.submit {
			val entry = try {
				load(url, w, h)
			} catch (e: Exception) {
				Entry(null, 0, 0)
			} catch (e: OutOfMemoryError) {
				Entry(null, 0, 0)
			}
			remember(key, entry)
			loading.remove(key)
			SwingUtilities.invokeLater(ready)
		}
		return null
	}

	private fun load(url: String, w: Int, h: Int): Entry {
		val original = ImageIO.read(ByteArrayInputStream(Modrinth.bytes(url))) ?: return Entry(null, 0, 0)
		// twice the box, so it stays sharp on scaled displays
		val s = minOf(1.0, maxOf(w * 2.0 / original.width, h * 2.0 / original.height))
		val sw = maxOf(1, Math.round(original.width * s).toInt())
		val sh = maxOf(1, Math.round(original.height * s).toInt())
		val scaled = BufferedImage(sw, sh, BufferedImage.TYPE_INT_ARGB)
		scaled.createGraphics().apply {
			drawImage(original.getScaledInstance(sw, sh, Image.SCALE_SMOOTH), 0, 0, null)
			dispose()
		}
		return Entry(scaled.toPicture(), original.width, original.height)
	}
}
