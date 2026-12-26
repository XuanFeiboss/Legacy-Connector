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
 * constant pool through one name mapper ({@code internalName -> loader internalName}); when a member
 * mapper is given, rewrites the member names of field/method references ({@code Fieldref},
 * {@code Methodref}, {@code InterfaceMethodref}) through it; when a constructor redirect is given,
 * rewrites calls to constructors that no longer exist on the host into calls to a static factory.
 * Everything else is copied byte for byte.
 *
 * <p>Rewritten: {@code CONSTANT_Class} names (including array classes and the {@code this_class} the
 * class is defined under), descriptors in {@code CONSTANT_NameAndType} and {@code CONSTANT_MethodType},
 * the class's own field/method descriptors (field_info / method_info {@code descriptor_index} pointed at
 * appended Utf8 entries, so a class whose own methods take/return a renamed Minecraft type gets the
 * remapped descriptor the JVM checks), the member name of the three reference kinds (owner-aware: a
 * shared {@code NameAndType} is copied, not mutated, when one owner needs a different name), and
 * redirected {@code new X; dup; args; invokespecial X.<init>} sequences (same byte length: {@code new}
 * and {@code dup} become {@code nop}, {@code invokespecial} becomes {@code invokestatic} calling the
 * factory). Not rewritten: string constants, generic {@code Signature} attributes, {@code InvokeDynamic}
 * names (rare in 1.12.2 Forge mods).</p>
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

    /** Maps a constructor call ({@code owner.<init>(desc)}) to a static factory on the same owner, or null. */
    @FunctionalInterface
    public interface ConstructorRedirect {
        /**
         * @param owner source owner internal name (as written in the legacy class)
         * @param desc  source constructor descriptor
         * @return {@code {factoryName, factoryDescriptor}} already in the mapped (host) name space, or null
         */
        String[] map(String owner, String desc);
    }

    /** Remaps class references only (member names are left untouched). */
    public static byte[] remap(byte[] classBytes, UnaryOperator<String> classNameMapper) throws IOException {
        return remap(classBytes, classNameMapper, null, null);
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
        return remap(classBytes, classNameMapper, memberMapper, null);
    }

    /**
     * Remaps the class references and member names of {@code classBytes}; when {@code redirects} is
     * non-null, constructor calls it maps are rewritten to the static factory it names.
     *
     * @return the new class bytes, or the same array when nothing changed
     * @throws IOException when the input is not a class file this rewriter understands
     */
    public static byte[] remap(
            byte[] classBytes,
            UnaryOperator<String> classNameMapper,
            MemberMapper memberMapper,
            ConstructorRedirect redirects)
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

        // Pre-pass: constructor calls the redirect maps ({@code <init>} refs). Recorded per Methodref.
        String[] redirectName = new String[count];
        String[] redirectDesc = new String[count];
        String[] redirectOwner = new String[count];
        boolean[] redirected = new boolean[count];
        if (redirects != null) {
            for (int i = 1; i < count; i++) {
                if (tags[i] != 10) continue; // CONSTANT_Methodref
                int nat = b[i];
                if (!"<init>".equals(utf8[a[nat]])) continue;
                String owner = utf8[a[a[i]]];
                String desc = utf8[b[nat]];
                String[] r = redirects.map(owner, desc);
                if (r == null) continue;
                redirectName[i] = r[0];
                redirectDesc[i] = r[1];
                redirectOwner[i] = safe.apply(owner);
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
                case 9, 10, 11 -> { // field/method reference
                    if (redirectName[i] != null) { // constructor → static factory: copy the NameAndType with the factory name/descriptor
                        int nameIdx = intern(redirectName[i], utf8Index, appended, count);
                        int descIdx = intern(redirectDesc[i], utf8Index, appended, count);
                        b[i] = appendNameAndType(nameIdx, descIdx, appended, count);
                        redirected[i] = true;
                        changed[0] = true;
                        break;
                    }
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

        // The class's own field/method descriptors are plain CONSTANT_Utf8 in the class structure (not
        // NameAndType entries), so the pool pass above never sees them. Walk the class structure and point
        // every field_info / method_info descriptor_index whose descriptor changes at a fresh Utf8 entry.
        int[] ownDescriptor = new int[tail.length]; // offset → new pool index (0 = none)
        boolean[] patched = {false};
        for (int off : ownDescriptorOffsets(tail)) {
            if (off < 0 || off + 2 > tail.length) continue;
            int idx = u2(tail, off);
            if (idx <= 0 || idx >= count || tags[idx] != 1) continue;
            String desc = utf8[idx];
            String mapped = rewriteDescriptor(desc, safe);
            if (!mapped.equals(desc)) {
                ownDescriptor[off] = intern(mapped, utf8Index, appended, count);
                patched[0] = true;
            }
        }

        // Redirected constructors: in every method's Code attribute turn `new X; dup; args; invokespecial
        // X.<init>` into `nop nop nop; nop; args; invokestatic factory` (same byte length, so branch
        // offsets, line numbers, exception tables and stack map offsets stay valid).
        boolean anyRedirected = false;
        for (int i = 1; i < count && !anyRedirected; i++) anyRedirected = redirected[i];
        byte[] codeTail = null;
        if (anyRedirected) {
            // Constant pool view after the rewrite pass: original Utf8 entries + the Utf8 entries appended above.
            String[] poolUtf8 = new String[count + appended.size()];
            System.arraycopy(utf8, 0, poolUtf8, 0, count);
            for (int k = 0; k < appended.size(); k++) {
                if (appended.get(k) instanceof String str) poolUtf8[count + k] = str;
            }
            List<int[]> ranges = codeRanges(tail, utf8);
            if (!ranges.isEmpty()) {
                byte[] candidate = null;
                boolean any = false;
                for (int[] range : ranges) {
                    if (candidate == null) candidate = tail.clone();
                    any |= patchRedirectedConstructors(candidate, range[0], range[1], poolUtf8, tags, a, redirected, redirectOwner);
                }
                if (any) codeTail = candidate;
            }
        }

        if (!changed[0] && !patched[0] && codeTail == null) return classBytes;
        if (patched[0] || codeTail != null) {
            byte[] patchedTail = codeTail != null ? codeTail : tail.clone();
            for (int off = 0; off < ownDescriptor.length - 1; off++) {
                if (ownDescriptor[off] == 0) continue;
                patchedTail[off] = (byte) (ownDescriptor[off] >> 8);
                patchedTail[off + 1] = (byte) ownDescriptor[off];
            }
            tail = patchedTail;
        }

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

    private static int u2(byte[] bytes, int off) {
        return ((bytes[off] & 0xff) << 8) | (bytes[off + 1] & 0xff);
    }

    private static int s4(byte[] bytes, int off) {
        return ((bytes[off] & 0xff) << 24) | ((bytes[off + 1] & 0xff) << 16) | ((bytes[off + 2] & 0xff) << 8) | (bytes[off + 3] & 0xff);
    }

    private static long u4(byte[] bytes, int off) {
        return s4(bytes, off) & 0xffffffffL;
    }

    /**
     * Offsets (into the post-constant-pool tail: access_flags, this_class, super_class, interfaces,
     * fields, methods, attributes) of every field_info / method_info {@code descriptor_index}.
     */
    private static List<Integer> ownDescriptorOffsets(byte[] tail) {
        List<Integer> offsets = new ArrayList<>();
        if (tail.length < 8) return offsets;
        int p = 8 + 2 * u2(tail, 6); // skip access_flags, this_class, super_class, interfaces
        for (int section = 0; section < 2; section++) { // 0 = fields, 1 = methods
            if (p + 2 > tail.length) return offsets;
            int members = u2(tail, p);
            p += 2;
            for (int m = 0; m < members; m++) {
                if (p + 8 > tail.length) return offsets;
                offsets.add(p + 4); // descriptor_index: access_flags(2) name_index(2) descriptor_index(2)
                int attributes = u2(tail, p + 6);
                p += 8;
                for (int k = 0; k < attributes; k++) {
                    if (p + 6 > tail.length) return offsets;
                    long length = u4(tail, p + 2);
                    if (length > tail.length - p - 6) return offsets;
                    p += 6 + (int) length;
                }
            }
        }
        return offsets;
    }

    /** `{codeStartOffset in tail, codeLength}` of every method's {@code Code} attribute. */
    private static List<int[]> codeRanges(byte[] tail, String[] utf8) {
        List<int[]> ranges = new ArrayList<>();
        if (tail.length < 8) return ranges;
        int q = skipFieldsOnly(tail, 8 + 2 * u2(tail, 6));
        if (q < 0 || q + 2 > tail.length) return ranges;
        int methods = u2(tail, q);
        q += 2;
        for (int m = 0; m < methods; m++) {
            if (q + 8 > tail.length) return ranges;
            int attributes = u2(tail, q + 6);
            q += 8;
            for (int k = 0; k < attributes; k++) {
                if (q + 6 > tail.length) return ranges;
                int nameIdx = u2(tail, q);
                long length = u4(tail, q + 2);
                if (length > tail.length - q - 6) return ranges;
                String name = nameIdx > 0 && nameIdx < utf8.length ? utf8[nameIdx] : null;
                if ("Code".equals(name) && length >= 8) {
                    int body = q + 6;
                    long codeLen = u4(tail, body + 4);
                    if (codeLen > 0 && codeLen <= length - 8) ranges.add(new int[]{body + 8, (int) codeLen});
                }
                q += 6 + (int) length;
            }
        }
        return ranges;
    }

    private static int skipFieldsOnly(byte[] tail, int p) {
        if (p + 2 > tail.length) return -1;
        int fields = u2(tail, p);
        p += 2;
        for (int m = 0; m < fields; m++) {
            if (p + 8 > tail.length) return -1;
            int attributes = u2(tail, p + 6);
            p += 8;
            for (int k = 0; k < attributes; k++) {
                if (p + 6 > tail.length) return -1;
                long length = u4(tail, p + 2);
                if (length > tail.length - p - 6) return -1;
                p += 6 + (int) length;
            }
        }
        return p;
    }

    private static final int OP_NEW = 0xbb;
    private static final int OP_DUP = 0x59;
    private static final int OP_INVOKESPECIAL = 0xb7;
    private static final int OP_INVOKESTATIC = 0xb8;

    /**
     * Patches one method's code bytes in place: for every {@code new X} followed (straight-line) by an
     * {@code invokespecial X.<init>} whose Methodref was redirected, nops the {@code new} (and a {@code dup}
     * right after it) and turns the {@code invokespecial} into an {@code invokestatic} of the factory.
     * Only straight-line code is considered; a branch, another {@code new} or a non-redirected
     * {@code invokespecial} ends the scan.
     */
    private static boolean patchRedirectedConstructors(byte[] code, int codeStart, int codeLen, String[] utf8, int[] tags,
            int[] a, boolean[] redirected, String[] redirectOwner) {
        boolean any = false;
        int pc = 0;
        while (pc < codeLen) {
            int abs = codeStart + pc;
            int op = code[abs] & 0xff;
            int insnLen = instructionLength(code, codeStart, pc, codeLen);
            if (insnLen <= 0) break;
            if (op == OP_NEW && insnLen == 3) {
                int classIdx = u2(code, abs + 1);
                String newClass = null;
                if (classIdx > 0 && classIdx < a.length && tags[classIdx] == 7 && a[classIdx] < utf8.length) {
                    newClass = utf8[a[classIdx]];
                }
                int nextPc = pc + 3;
                boolean dup = nextPc < codeLen && (code[codeStart + nextPc] & 0xff) == OP_DUP;
                int scanPc = dup ? nextPc + 1 : nextPc;
                while (scanPc < codeLen) {
                    int sAbs = codeStart + scanPc;
                    int sOp = code[sAbs] & 0xff;
                    int sLen = instructionLength(code, codeStart, scanPc, codeLen);
                    if (sLen <= 0) break;
                    if (sOp == OP_INVOKESPECIAL) {
                        int ref = u2(code, sAbs + 1);
                        if (ref > 0 && ref < redirected.length && redirected[ref] && newClass != null
                                && newClass.equals(redirectOwner[ref])) {
                            code[abs] = 0;
                            code[abs + 1] = 0;
                            code[abs + 2] = 0;
                            if (dup) code[codeStart + nextPc] = 0;
                            code[sAbs] = (byte) OP_INVOKESTATIC;
                            any = true;
                        }
                        break;
                    }
                    if (sOp == OP_NEW || isControlFlow(sOp)) break;
                    scanPc += sLen;
                }
            }
            pc += insnLen;
        }
        return any;
    }

    private static boolean isControlFlow(int op) {
        return (op >= 0x99 && op <= 0xa9)
                || (op >= 0xac && op <= 0xb1)
                || op == 0xaa
                || op == 0xab
                || op == 0xbf
                || op == 0xc6
                || op == 0xc7
                || op == 0xc8
                || op == 0xc9;
    }

    /** JVM instruction length in bytes ({@code pc} is relative to the start of the code array), or -1. */
    private static int instructionLength(byte[] code, int codeStart, int pc, int len) {
        if (pc < 0 || pc >= len) return -1;
        int op = code[codeStart + pc] & 0xff;
        switch (op) {
            case 0x10, 0x12, 0x15, 0x16, 0x17, 0x18, 0x19, 0x36, 0x37, 0x38, 0x39, 0x3a, 0xa9, 0xbc -> {
                return 2;
            }
            case 0x11, 0x13, 0x14, 0x84, 0x99, 0x9a, 0x9b, 0x9c, 0x9d, 0x9e, 0x9f, 0xa0, 0xa1, 0xa2, 0xa3, 0xa4,
                    0xa5, 0xa6, 0xa7, 0xa8, 0xb2, 0xb3, 0xb4, 0xb5, 0xb6, 0xb7, 0xb8, 0xbb, 0xbd, 0xc0, 0xc1, 0xc6, 0xc7 -> {
                return 3;
            }
            case 0xb9, 0xba, 0xc8, 0xc9 -> {
                return 5;
            }
            case 0xc5 -> {
                return 4;
            }
            case 0xc4 -> { // wide
                if (pc + 1 >= len) return -1;
                return (code[codeStart + pc + 1] & 0xff) == 0x84 ? 6 : 4;
            }
            case 0xaa -> { // tableswitch
                int p = pc + 1 + ((4 - ((pc + 1) % 4)) % 4);
                if (p + 12 > len) return -1;
                int low = s4(code, codeStart + p + 4);
                int high = s4(code, codeStart + p + 8);
                if (high < low) return -1;
                long size = (long) p + 12 + 4L * ((long) high - low + 1);
                return size > len || size <= pc ? -1 : (int) (size - pc);
            }
            case 0xab -> { // lookupswitch
                int p = pc + 1 + ((4 - ((pc + 1) % 4)) % 4);
                if (p + 8 > len) return -1;
                int npairs = s4(code, codeStart + p + 4);
                if (npairs < 0) return -1;
                long size = (long) p + 8 + 8L * npairs;
                return size > len || size <= pc ? -1 : (int) (size - pc);
            }
            default -> {
                if (op <= 0x0f
                        || (op >= 0x1a && op <= 0x35)
                        || (op >= 0x3b && op <= 0x83)
                        || (op >= 0x85 && op <= 0x98)
                        || (op >= 0xac && op <= 0xb1)
                        || op == 0xbe
                        || op == 0xbf
                        || op == 0xc2
                        || op == 0xc3
                        || op == 0xca
                        || op == 0xfe
                        || op == 0xff) {
                    return 1;
                }
                return -1;
            }
        }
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