package org.kylebeep.legacyconnector.fabric;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

/**
 * Class-file rewriter of the Fabric translation pipeline: rewrites every class reference in a class's
 * constant pool through one name mapper ({@code internalName -> loader internalName}) and copies the rest
 * of the class file byte for byte.
 *
 * <p>Rewritten: {@code CONSTANT_Class} names (including array classes and the {@code this_class} the class
 * is defined under), descriptors in {@code CONSTANT_NameAndType} (field and method types) and
 * {@code CONSTANT_MethodType}. Not rewritten (members, not classes): field/method names, string constants,
 * generic {@code Signature} attributes.</p>
 *
 * <p>No ASM: the mod runs at preLaunch and only gets the JDK and fabric-loader-visible classes.</p>
 */
public final class ClassFileRemapper {
    private ClassFileRemapper() {}

    /**
     * Remaps the class references of {@code classBytes}.
     *
     * @return the new class bytes, or the same array when no reference changed
     * @throws IOException when the input is not a class file this rewriter understands
     */
    public static byte[] remap(byte[] classBytes, UnaryOperator<String> classNameMapper) throws IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(classBytes));
        if (in.readInt() != 0xCAFEBABE) throw new IOException("not a class file");
        int minor = in.readUnsignedShort();
        int major = in.readUnsignedShort();
        int count = in.readUnsignedShort();

        int[] tags = new int[count];
        String[] utf8 = new String[count];
        int[] a = new int[count];
        int[] b = new int[count];
        long[] raw = new long[count];
        for (int i = 1; i < count; i++) {
            int tag = in.readUnsignedByte();
            tags[i] = tag;
            switch (tag) {
                case 1 -> utf8[i] = in.readUTF();
                case 3, 4 -> raw[i] = in.readInt();
                case 5, 6 -> {
                    raw[i] = in.readLong();
                    i++;
                }
                case 7, 8, 16, 19, 20 -> a[i] = in.readUnsignedShort();
                case 9, 10, 11, 12, 17, 18 -> {
                    a[i] = in.readUnsignedShort();
                    b[i] = in.readUnsignedShort();
                }
                case 15 -> {
                    a[i] = in.readUnsignedByte();
                    b[i] = in.readUnsignedShort();
                }
                default -> throw new IOException("unsupported constant pool tag " + tag);
            }
        }
        byte[] tail = in.readAllBytes();
        if (tail.length < 2) throw new IOException("truncated class file");

        // The class keeps the name of its jar entry: never map the class's own CONSTANT_Class.
        String ownName = utf8[a[((tail[2] & 0xff) << 8) | (tail[3] & 0xff)]];
        UnaryOperator<String> safe = name -> name.equals(ownName) ? name : classNameMapper.apply(name);

        Map<String, Integer> utf8Index = new HashMap<>();
        for (int i = 1; i < count; i++) {
            if (tags[i] == 1 && !utf8Index.containsKey(utf8[i])) utf8Index.put(utf8[i], i);
        }
        List<String> appended = new ArrayList<>();
        boolean[] changed = {false};

        for (int i = 1; i < count; i++) {
            switch (tags[i]) {
                case 7 -> { // CONSTANT_Class
                    String name = utf8[a[i]];
                    String mapped = name.startsWith("[") ? rewriteDescriptor(name, safe) : safe.apply(name);
                    if (!mapped.equals(name)) {
                        a[i] = intern(mapped, utf8Index, appended, count);
                        changed[0] = true;
                    }
                }
                case 12 -> { // CONSTANT_NameAndType: descriptor only (member names are not class names)
                    String desc = utf8[b[i]];
                    String mapped = rewriteDescriptor(desc, safe);
                    if (!mapped.equals(desc)) {
                        b[i] = intern(mapped, utf8Index, appended, count);
                        changed[0] = true;
                    }
                }
                case 16 -> { // CONSTANT_MethodType
                    String desc = utf8[a[i]];
                    String mapped = rewriteDescriptor(desc, safe);
                    if (!mapped.equals(desc)) {
                        a[i] = intern(mapped, utf8Index, appended, count);
                        changed[0] = true;
                    }
                }
                default -> {
                }
            }
        }
        if (!changed[0]) return classBytes;

        ByteArrayOutputStream bytes = new ByteArrayOutputStream(classBytes.length + 64);
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeInt(0xCAFEBABE);
        out.writeShort(minor);
        out.writeShort(major);
        out.writeShort(count + appended.size());
        for (int i = 1; i < count; i++) {
            int tag = tags[i];
            out.writeByte(tag);
            switch (tag) {
                case 1 -> out.writeUTF(utf8[i]);
                case 3, 4 -> out.writeInt((int) raw[i]);
                case 5, 6 -> {
                    out.writeLong(raw[i]);
                    i++;
                }
                case 7, 8, 16, 19, 20 -> out.writeShort(a[i]);
                case 9, 10, 11, 12, 17, 18 -> {
                    out.writeShort(a[i]);
                    out.writeShort(b[i]);
                }
                case 15 -> {
                    out.writeByte(a[i]);
                    out.writeShort(b[i]);
                }
                default -> throw new IOException("unsupported constant pool tag " + tag);
            }
        }
        for (String s : appended) {
            out.writeByte(1);
            out.writeUTF(s);
        }
        out.write(tail);
        out.flush();
        return bytes.toByteArray();
    }

    private static int intern(String value, Map<String, Integer> utf8Index, List<String> appended, int count) {
        Integer existing = utf8Index.get(value);
        if (existing != null) return existing;
        int index = count + appended.size();
        appended.add(value);
        utf8Index.put(value, index);
        return index;
    }

    /**
     * Rewrites a JVM descriptor (field/method descriptor, array descriptor): every {@code L...;} class
     * name goes through {@code mapper}; primitives and array brackets are copied.
     */
    public static String rewriteDescriptor(String desc, UnaryOperator<String> mapper) {
        int start = desc.indexOf('L');
        if (start < 0) return desc;
        StringBuilder out = new StringBuilder(desc.length());
        int i = 0;
        while (i < desc.length()) {
            char c = desc.charAt(i);
            if (c == 'L') {
                int end = desc.indexOf(';', i);
                if (end < 0) {
                    out.append(desc, i, desc.length());
                    break;
                }
                String name = desc.substring(i + 1, end);
                String mapped = mapper.apply(name);
                out.append('L').append(mapped).append(';');
                i = end + 1;
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }
}