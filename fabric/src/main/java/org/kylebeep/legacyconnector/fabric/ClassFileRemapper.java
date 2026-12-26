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
 * constant pool through one name mapper ({@code internalName -> loader internalName}) and, when a
 * member mapper is given, rewrites the member names of field/method references ({@code Fieldref},
 * {@code Methodref}, {@code InterfaceMethodref}) through it. Everything else is copied byte for byte.
 *
 * <p>Rewritten: {@code CONSTANT_Class} names (including array classes and the {@code this_class} the
 * class is defined under), descriptors in {@code CONSTANT_NameAndType} and {@code CONSTANT_MethodType},
 * and the member name of the three reference kinds (owner-aware: a shared {@code NameAndType} is copied,
 * not mutated, when one owner needs a different name). Not rewritten: string constants, generic
 * {@code Signature} attributes, {@code InvokeDynamic} names (rare in 1.12.2 Forge mods).</p>
 *
 * <p>No ASM: the mod runs at preLaunch and only gets the JDK and fabric-loader-visible classes.</p>
 */
public final class ClassFileRemapper {
    private ClassFileRemapper() {}

    /** Maps a member (owner/name/descriptor in their source, as-written forms) to a new member name, or null to leave it. */
    @FunctionalInterface
    public interface MemberMapper {
        String map(String owner, String name, String desc);
    }

    /** Remaps class references only (member names are left untouched). */
    public static byte[] remap(byte[] classBytes, UnaryOperator<String> classNameMapper) throws IOException {
        return remap(classBytes, classNameMapper, null);
    }

    /**
     * Remaps the class references of {@code classBytes} and, when {@code memberMapper} is non-null, the
     * member names of field/method references.
     *
     * @return the new class bytes, or the same array when nothing changed
     * @throws IOException when the input is not a class file this rewriter understands
     */
    public static byte[] remap(byte[] classBytes, UnaryOperator<String> classNameMapper, MemberMapper memberMapper)
            throws IOException {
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
        // Entries appended to the pool after the original ones: a String is CONSTANT_Utf8, an int[]{nameIdx, descIdx} is CONSTANT_NameAndType.
        List<Object> appended = new ArrayList<>();
        boolean[] changed = {false};

        // Pre-pass (before any mutation): the member name of each field/method reference, computed from the
        // original owner/name/descriptor, and the remapped descriptor of each NameAndType.
        String[] remappedDesc = new String[count];
        String[] memberName = new String[count];
        if (memberMapper != null) {
            for (int i = 1; i < count; i++) {
                int tag = tags[i];
                if (tag == 9 || tag == 10 || tag == 11) {
                    String owner = utf8[a[a[i]]];
                    int nat = b[i];
                    String name = utf8[a[nat]];
                    String desc = utf8[b[nat]];
                    String mapped = memberMapper.map(owner, name, desc);
                    if (mapped != null && !mapped.equals(name)) memberName[i] = mapped;
                }
            }
        }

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
                case 12 -> { // CONSTANT_NameAndType: descriptor only (the member name is handled per reference)
                    String desc = utf8[b[i]];
                    String mapped = rewriteDescriptor(desc, safe);
                    if (!mapped.equals(desc)) {
                        remappedDesc[i] = mapped;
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
                case 9, 10, 11 -> { // field/method reference: rewrite its member name by copying the NameAndType
                    if (memberName[i] == null) break;
                    int nat = b[i];
                    String desc = remappedDesc[nat] != null ? remappedDesc[nat] : utf8[b[nat]];
                    int nameIdx = intern(memberName[i], utf8Index, appended, count);
                    int descIdx = intern(desc, utf8Index, appended, count);
                    b[i] = appendNameAndType(nameIdx, descIdx, appended, count);
                    changed[0] = true;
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
        for (Object entry : appended) {
            if (entry instanceof String s) {
                out.writeByte(1);
                out.writeUTF(s);
            } else {
                int[] nat = (int[]) entry;
                out.writeByte(12);
                out.writeShort(nat[0]);
                out.writeShort(nat[1]);
            }
        }
        out.write(tail);
        out.flush();
        return bytes.toByteArray();
    }

    private static int intern(String value, Map<String, Integer> utf8Index, List<Object> appended, int count) {
        Integer existing = utf8Index.get(value);
        if (existing != null) return existing;
        int index = count + appended.size();
        appended.add(value);
        utf8Index.put(value, index);
        return index;
    }

    private static int appendNameAndType(int nameIdx, int descIdx, List<Object> appended, int count) {
        int index = count + appended.size();
        appended.add(new int[]{nameIdx, descIdx});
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
