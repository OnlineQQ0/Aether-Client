package dev.aether.util;

import com.sun.jna.Callback;
import com.sun.jna.CallbackReference;
import com.sun.jna.Function;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.NativeLibrary;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.Guid;
import com.sun.jna.platform.win32.Ole32;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.PointerByReference;
import dev.aether.AetherClient;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * The sound of this game alone, as it leaves for the speakers: Windows' process loopback (10 version 2004 and newer)
 * hands over what this process and its children play, without Discord, music or anything else on the computer. It
 * comes as 48 kHz 16-bit stereo; the recorder takes it in even slices that match its frames.
 *
 * Windows only offers this through COM, so the few interfaces needed are called by their slots, and the one callback
 * Windows wants is a tiny object built here.
 */
public final class GameAudio {
	public static final int RATE = 48000, BYTES_PER_FRAME = 4;
	/** Never more than this behind: the capture clock and the wall clock drift apart slowly. */
	private static final int MAX_BACKLOG = RATE / 10 * BYTES_PER_FRAME;

	private static final Guid.GUID IID_AUDIO_CLIENT = new Guid.GUID("{1CB9AD4C-DBFA-4C32-B178-C2F568A703B2}");
	private static final Guid.GUID IID_CAPTURE_CLIENT = new Guid.GUID("{C8ADBD64-E71E-48A0-A4DE-185C395CD317}");
	private static final Guid.GUID IID_UNKNOWN = new Guid.GUID("{00000000-0000-0000-C000-000000000046}");
	private static final Guid.GUID IID_COMPLETION_HANDLER = new Guid.GUID("{41D949AB-9862-444A-80F6-C261334DA5EB}");
	private static final Guid.GUID IID_AGILE = new Guid.GUID("{94EA2B94-E9CC-49E0-C0FF-EE64CA8F5B90}");
	private static final int E_NOINTERFACE = 0x80004002;
	private static final int AUDCLNT_STREAMFLAGS_LOOPBACK = 0x00020000, AUTOCONVERTPCM = 0x80000000, SRC_DEFAULT_QUALITY = 0x08000000;
	private static final int AUDCLNT_BUFFERFLAGS_SILENT = 0x2;

	private final byte[] ring = new byte[RATE * BYTES_PER_FRAME];
	private int head, size;
	private final Thread thread;
	private volatile boolean running = true;
	private final CountDownLatch ready = new CountDownLatch(1);
	private volatile boolean started;

	private GameAudio() {
		thread = new Thread(this::capture, "Aether replay sound");
		thread.setDaemon(true);
		thread.start();
	}

	/** The capture, once Windows has agreed to it; null where it can't be had (older Windows, no sound device). */
	public static GameAudio start() {
		if (!com.sun.jna.Platform.isWindows()) return null;
		GameAudio audio = new GameAudio();
		try {
			audio.ready.await(5, TimeUnit.SECONDS);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
		if (audio.started) return audio;
		audio.stop();
		return null;
	}

	/** Fills the slice with the oldest sound not handed out yet, and silence where there is none. */
	public synchronized void read(byte[] slice) {
		if (size > MAX_BACKLOG) skip(size - slice.length);
		int n = Math.min(slice.length, size);
		for (int i = 0; i < n; i++) slice[i] = ring[(head + i) % ring.length];
		java.util.Arrays.fill(slice, n, slice.length, (byte) 0);
		skip(n);
	}

	private void skip(int n) {
		head = (head + n) % ring.length;
		size -= n;
	}

	private synchronized void put(Pointer data, int bytes, boolean silent) {
		for (int i = 0; i < bytes; i++) {
			if (size == ring.length) skip(BYTES_PER_FRAME);
			ring[(head + size) % ring.length] = silent ? 0 : data.getByte(i);
			size++;
		}
	}

	public void stop() {
		running = false;
		thread.interrupt();
	}

	private void capture() {
		Ole32.INSTANCE.CoInitializeEx(null, Ole32.COINIT_MULTITHREADED);
		Pointer client = null, capture = null;
		try {
			client = activate();
			if (client == null) return;
			Memory format = new Memory(18);
			format.clear();
			format.setShort(0, (short) 1);
			format.setShort(2, (short) 2);
			format.setInt(4, RATE);
			format.setInt(8, RATE * BYTES_PER_FRAME);
			format.setShort(12, (short) BYTES_PER_FRAME);
			format.setShort(14, (short) 16);
			// a fifth of a second of buffer; shared mode converts whatever the game plays into this format
			int hr = call(client, 3, 0, AUDCLNT_STREAMFLAGS_LOOPBACK | AUTOCONVERTPCM | SRC_DEFAULT_QUALITY, 2_000_000L, 0L, format, Pointer.NULL);
			if (hr != 0) throw new IllegalStateException("Initialize " + Integer.toHexString(hr));
			PointerByReference service = new PointerByReference();
			hr = call(client, 14, IID_CAPTURE_CLIENT.getPointer(), service);
			if (hr != 0) throw new IllegalStateException("GetService " + Integer.toHexString(hr));
			capture = service.getValue();
			hr = call(client, 10);
			if (hr != 0) throw new IllegalStateException("Start " + Integer.toHexString(hr));
			started = true;
			ready.countDown();
			AetherClient.LOG.info("Replay: recording the game's sound");
			PointerByReference data = new PointerByReference();
			IntByReference frames = new IntByReference(), flags = new IntByReference(), next = new IntByReference();
			while (running) {
				Thread.sleep(10);
				while (call(capture, 5, next) == 0 && next.getValue() > 0) {
					if (call(capture, 3, data, frames, flags, Pointer.NULL, Pointer.NULL) != 0) break;
					put(data.getValue(), frames.getValue() * BYTES_PER_FRAME, (flags.getValue() & AUDCLNT_BUFFERFLAGS_SILENT) != 0);
					call(capture, 4, frames.getValue());
				}
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		} catch (RuntimeException e) {
			AetherClient.LOG.warn("Replay: no game sound: {}", e.toString());
		} finally {
			if (client != null && started) call(client, 11);
			release(capture);
			release(client);
			ready.countDown();
			Ole32.INSTANCE.CoUninitialize();
		}
	}

	/** Asks Windows for an audio client that hears this process and its children. */
	private Pointer activate() throws InterruptedException {
		// AUDIOCLIENT_ACTIVATION_PARAMS: process loopback, this process, its whole tree included
		Memory params = new Memory(12);
		params.setInt(0, 1);
		params.setInt(4, (int) ProcessHandle.current().pid());
		params.setInt(8, 0);
		// PROPVARIANT holding a BLOB with those parameters
		Memory variant = new Memory(24);
		variant.clear();
		variant.setShort(0, (short) 65);
		variant.setInt(8, 12);
		variant.setPointer(16, params);

		CountDownLatch done = new CountDownLatch(1);
		Handler handler = new Handler(done);
		PointerByReference operation = new PointerByReference();
		Function activate = NativeLibrary.getInstance("Mmdevapi").getFunction("ActivateAudioInterfaceAsync");
		int hr = activate.invokeInt(new Object[]{new com.sun.jna.WString("VAD\\Process_Loopback"), IID_AUDIO_CLIENT.getPointer(), variant, handler.object, operation});
		if (hr != 0) throw new IllegalStateException("ActivateAudioInterfaceAsync " + Integer.toHexString(hr));
		try {
			if (!done.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("activation timed out");
			IntByReference result = new IntByReference();
			PointerByReference client = new PointerByReference();
			hr = call(operation.getValue(), 3, result, client);
			if (hr != 0 || result.getValue() != 0) throw new IllegalStateException("activation " + Integer.toHexString(hr) + "/" + Integer.toHexString(result.getValue()));
			return client.getValue();
		} finally {
			release(operation.getValue());
			handler.keep();
		}
	}

	/** Calls slot index of a COM object's table. */
	private static int call(Pointer object, int index, Object... args) {
		Pointer table = object.getPointer(0);
		Function function = Function.getFunction(table.getPointer((long) index * Native.POINTER_SIZE));
		Object[] all = new Object[args.length + 1];
		all[0] = object;
		System.arraycopy(args, 0, all, 1, args.length);
		return function.invokeInt(all);
	}

	private static void release(Pointer object) {
		if (object != null) call(object, 2);
	}

	/** IActivateAudioInterfaceCompletionHandler: lives as long as this object, which the activation keeps reachable. */
	private static final class Handler {
		interface QueryInterface extends Callback {
			int invoke(Pointer self, Pointer iid, Pointer out);
		}

		interface Count extends Callback {
			int invoke(Pointer self);
		}

		interface Completed extends Callback {
			int invoke(Pointer self, Pointer operation);
		}

		private final QueryInterface query;
		private final Count addRef, releaseRef;
		private final Completed completed;
		private final Memory table = new Memory(4L * Native.POINTER_SIZE);
		final Memory object = new Memory(Native.POINTER_SIZE);

		Handler(CountDownLatch done) {
			query = (self, iid, out) -> {
				Guid.GUID asked = new Guid.GUID(iid);
				boolean known = asked.equals(IID_UNKNOWN) || asked.equals(IID_COMPLETION_HANDLER) || asked.equals(IID_AGILE);
				out.setPointer(0, known ? self : Pointer.NULL);
				return known ? 0 : E_NOINTERFACE;
			};
			addRef = self -> 1;
			releaseRef = self -> 1;
			completed = (self, operation) -> {
				done.countDown();
				return 0;
			};
			table.setPointer(0, CallbackReference.getFunctionPointer(query));
			table.setPointer(Native.POINTER_SIZE, CallbackReference.getFunctionPointer(addRef));
			table.setPointer(2L * Native.POINTER_SIZE, CallbackReference.getFunctionPointer(releaseRef));
			table.setPointer(3L * Native.POINTER_SIZE, CallbackReference.getFunctionPointer(completed));
			object.setPointer(0, table);
		}

		/** Keeps the callbacks from being collected until the activation is over. */
		void keep() {
			java.lang.ref.Reference.reachabilityFence(this);
		}
	}
}
