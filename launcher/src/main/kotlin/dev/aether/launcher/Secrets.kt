package dev.aether.launcher

import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.ptr.IntByReference
import java.util.Base64

/**
 * Keeps a secret in the settings file so that only this Windows user on this computer can read it: Windows encrypts it
 * (DPAPI) with this computer's id mixed in, the way the client keeps server passwords. What stays possible: a program
 * running as the same Windows user can ask Windows to decrypt it too.
 */
object Secrets {
	/** Null when Windows won't do it. [purpose] has to be the same for opening. */
	fun seal(secret: String, purpose: String): String? =
		crypt(secret.toByteArray(Charsets.UTF_8), purpose, open = false)?.let { Base64.getEncoder().encodeToString(it) }

	/** Null when it was sealed by another user, on another computer, before Windows was reinstalled or for something else. */
	fun open(sealed: String, purpose: String): String? {
		val bytes = try {
			Base64.getDecoder().decode(sealed)
		} catch (e: IllegalArgumentException) {
			return null
		}
		return crypt(bytes, purpose, open = true)?.toString(Charsets.UTF_8)
	}

	private fun crypt(bytes: ByteArray, purpose: String, open: Boolean): ByteArray? {
		val crypt32 = crypt32 ?: return null
		val machine = machine ?: return null
		if (bytes.isEmpty()) return null
		val given = Memory(bytes.size.toLong()).apply { write(0, bytes, 0, bytes.size) }
		val mixedIn = "$purpose\n$machine".toByteArray(Charsets.UTF_8).let { salt -> Memory(salt.size.toLong()).apply { write(0, salt, 0, salt.size) } }
		val result = blob(null)
		val done = if (open) crypt32.CryptUnprotectData(blob(given), null, blob(mixedIn), null, null, NO_WINDOWS, result)
		else crypt32.CryptProtectData(blob(given), null, blob(mixedIn), null, null, NO_WINDOWS, result)
		// used after the call as well: Java frees what it thinks nobody needs, and the blobs hold bare addresses
		given.clear()
		mixedIn.clear()
		if (!done) return null
		val made = result.getPointer(8)
		val size = result.getInt(0)
		return made.getByteArray(0, size).also {
			made.clear(size.toLong())
			kernel32?.LocalFree(made)
		}
	}

	/** DATA_BLOB: a length, four bytes of padding and an address. */
	private fun blob(data: Memory?) = Memory(16).apply {
		clear()
		if (data != null) {
			setInt(0, data.size().toInt())
			setPointer(8, data)
		}
	}

	/** This Windows installation's id; it changes when Windows is reinstalled, as the keys DPAPI uses do. */
	private val machine: String? by lazy {
		runCatching {
			val registry = Native.load("advapi32", Registry::class.java)
			val text = Memory(256)
			val size = IntByReference(256)
			val code = registry.RegGetValueW(LOCAL_MACHINE, WString("SOFTWARE\\Microsoft\\Cryptography"), WString("MachineGuid"), STRING_64, null, text, size)
			if (code == 0) text.getWideString(0) else null
		}.getOrNull()
	}
	private val crypt32: Crypt32? by lazy { runCatching { Native.load("crypt32", Crypt32::class.java) }.getOrNull() }
	private val kernel32: Heap? by lazy { runCatching { Native.load("kernel32", Heap::class.java) }.getOrNull() }

	private const val NO_WINDOWS = 1
	private val LOCAL_MACHINE = Pointer(0xFFFFFFFF80000002uL.toLong())
	/** RRF_RT_REG_SZ from the 64-bit part of the registry. */
	private const val STRING_64 = 0x00010002

	@Suppress("FunctionName")
	private interface Crypt32 : Library {
		fun CryptProtectData(data: Pointer, about: WString?, entropy: Pointer, reserved: Pointer?, prompt: Pointer?, flags: Int, out: Pointer): Boolean
		fun CryptUnprotectData(data: Pointer, about: Pointer?, entropy: Pointer, reserved: Pointer?, prompt: Pointer?, flags: Int, out: Pointer): Boolean
	}

	@Suppress("FunctionName")
	private interface Registry : Library {
		fun RegGetValueW(key: Pointer, path: WString, name: WString, flags: Int, type: IntByReference?, data: Pointer, size: IntByReference): Int
	}

	@Suppress("FunctionName")
	private interface Heap : Library {
		fun LocalFree(memory: Pointer): Pointer?
	}
}
