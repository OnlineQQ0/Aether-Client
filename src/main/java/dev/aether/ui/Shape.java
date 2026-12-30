package dev.aether.ui;

import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import org.joml.Vector3f;
import org.lwjgl.BufferUtils;

import java.nio.ByteBuffer;

/** Quads on their way to the video card, as the triangles of the menu's figure: place, texture, bone and normal of every corner. */
final class Shape {
	static final VertexFormat FORMAT = VertexFormat.builder()
			.add("Position", VertexFormatElement.POSITION)
			.add("UV0", VertexFormatElement.UV0)
			.add("Color", VertexFormatElement.COLOR)
			.add("Normal", VertexFormatElement.NORMAL)
			.padding(1)
			.build();
	private static final int QUAD = 6 * FORMAT.getVertexSize();

	private ByteBuffer bytes;
	private final Vector3f normal = new Vector3f(), side = new Vector3f();

	Shape(int quads) {
		bytes = BufferUtils.createByteBuffer(quads * QUAD);
	}

	void clear() {
		bytes.clear();
	}

	int vertices() {
		return bytes.position() / FORMAT.getVertexSize();
	}

	/** What was added so far, ready to be sent. */
	ByteBuffer written() {
		return bytes.duplicate().order(bytes.order()).flip();
	}

	/** For {@code bone}: as much of it left out, 0 to 1. Only the grass and what is drawn with it can be faint. */
	static int faint(int bone, float faint) {
		return bone | Math.round(255 * faint) << 8;
	}

	/** For {@code bone}: the half of an arm or a leg below its joint. */
	static int below(int bone) {
		return bone | 1 << 16;
	}

	/** A quad by its top left, top right and bottom left corners and its place in the texture from 0 to 1, seen from the front. */
	void add(int bone, Vector3f a, Vector3f b, Vector3f c, float u, float v, float w, float h) {
		if (bytes.remaining() < QUAD) {
			ByteBuffer larger = BufferUtils.createByteBuffer(bytes.capacity() * 2);
			bytes = larger.put(bytes.flip());
		}
		c.sub(a, normal).cross(b.sub(a, side)).normalize();
		float dx = b.x + c.x - a.x, dy = b.y + c.y - a.y, dz = b.z + c.z - a.z;
		corner(bone, a.x, a.y, a.z, u, v);
		corner(bone, c.x, c.y, c.z, u, v + h);
		corner(bone, b.x, b.y, b.z, u + w, v);
		corner(bone, b.x, b.y, b.z, u + w, v);
		corner(bone, c.x, c.y, c.z, u, v + h);
		corner(bone, dx, dy, dz, u + w, v + h);
	}

	private void corner(int bone, float x, float y, float z, float u, float v) {
		bytes.putFloat(x).putFloat(y).putFloat(z).putFloat(u).putFloat(v);
		bytes.put((byte) bone).put((byte) (bone >> 8)).put((byte) (bone >> 16)).put((byte) 0);
		bytes.put((byte) (normal.x * 127)).put((byte) (normal.y * 127)).put((byte) (normal.z * 127)).put((byte) 0);
	}

	/** The six sides of a box, each as its top left, top right and bottom left corner: front, back, left hand, right hand, top, bottom. */
	static Vector3f[][] sides(float x, float y, float z, float w, float h, float d) {
		float X = x + w, Y = y + h, Z = z + d;
		return new Vector3f[][]{
				{new Vector3f(x, Y, Z), new Vector3f(X, Y, Z), new Vector3f(x, y, Z)},
				{new Vector3f(X, Y, z), new Vector3f(x, Y, z), new Vector3f(X, y, z)},
				{new Vector3f(X, Y, Z), new Vector3f(X, Y, z), new Vector3f(X, y, Z)},
				{new Vector3f(x, Y, z), new Vector3f(x, Y, Z), new Vector3f(x, y, z)},
				{new Vector3f(x, Y, z), new Vector3f(X, Y, z), new Vector3f(x, Y, Z)},
				{new Vector3f(x, y, Z), new Vector3f(X, y, Z), new Vector3f(x, y, z)}};
	}
}
