package com.genius.superdrift3d;

import com.badlogic.gdx.Gdx;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;

/** The vertices remain local to each original part, including wheel pivots. */
final class CourseMesh {
    final String name;
    final float x, y, z;
    final boolean collision;
    final String[] materials;
    final float[] xyz, uv;
    final int[] indices, uvIndices, faceMaterials;

    boolean isWheel() {
        return name.equals("fl") || name.equals("fr") || name.equals("rl") || name.equals("rr");
    }

    static CourseMesh[] load(String className) {
        return read(Gdx.files.internal("mesh/" + className + ".bin").read());
    }

    static CourseMesh[] read(InputStream stream) {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(stream, 32768))) {
            CourseMesh[] parts = new CourseMesh[in.readUnsignedShort()];
            for (int i = 0; i < parts.length; ++i) parts[i] = new CourseMesh(in);
            if (in.read() != -1) throw new IOException("Unexpected geometry after last model");
            return parts;
        } catch (IOException e) {
            throw new IllegalArgumentException("Cannot read course geometry", e);
        }
    }

    private CourseMesh(DataInputStream in) throws IOException {
        name = in.readUTF();
        x = in.readInt();
        y = in.readInt();
        z = in.readInt();
        collision = in.readBoolean();
        boolean unit = in.readBoolean();
        materials = new String[in.readUnsignedByte()];
        int vCount = in.readUnsignedShort(), tCount = in.readUnsignedShort(), faces = in.readUnsignedShort();
        for (int i = 0; i < materials.length; ++i) materials[i] = in.readUTF();
        xyz = new float[vCount * 3];
        uv = new float[tCount * 2];
        for (int i = 0; i < xyz.length; ++i) xyz[i] = in.readFloat();
        for (int i = 0; i < uv.length; ++i) uv[i] = unit ? in.readUnsignedShort()/65535f : in.readFloat();
        indices = readIndices(in, faces * 3, vCount);
        uvIndices = readIndices(in, tCount == 0 ? 0 : faces * 3, tCount);
        faceMaterials = materials.length > 1 ? readIndices(in, faces, materials.length) : null;
    }

    private static int[] readIndices(DataInputStream in, int n, int count) throws IOException {
        int[] data = new int[n];
        for (int i = 0; i < n; ++i) data[i] = count <= 256 ? in.readUnsignedByte() : in.readUnsignedShort();
        return data;
    }
}
