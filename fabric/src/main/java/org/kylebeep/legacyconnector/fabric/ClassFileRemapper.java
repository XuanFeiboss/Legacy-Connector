package org.kylebeep.legacyconnector.fabric;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
 * factory); the argument code may branch (ternary / short-circuit arguments) as long as it only jumps
 * forward to the constructor call, in which case {@code StackMapTable} entries inside the argument region
 * lose their uninitialized entries and the tail is re-assembled. Not rewritten: string constants, generic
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

    /** Maps a constructor call ({@code owner.<init>(desc)}) to a static factory on the same owner, or null. */
    @FunctionalInterface
    public interface ConstructorRedirect {
        /**
         * @param owner source owner internal name (as written in the legacy class)
         * @param desc  source constructor descriptor
         * @return {@code {factoryName, factoryDescriptor}} already in the mapped (host) name space, or
         *         {@code {factoryName, factoryDescriptor, hostOwner}} to call a static factory on another
         *         host class (e.g. a LegacyHooks bridge); null to leave the construction as written
         */
        String[] map(String owner, String desc);
    }

    /**
     * Maps a field read ({@code getfield} / {@code getstatic}) of a field the host no longer has as a
     * field to a host getter with the same value type, or null. Returns {@code {getterName, getterDescriptor}}
     * already in host (mapped) name space. The getter replaces the field instruction in place (same length,
     * same stack effect), so stack map frames stay valid.
     */
    @FunctionalInterface
    public interface FieldGetterRedirect {
        String[] map(String owner, String name, String desc);
    }

    /**
     * Maps a member whose 1.21.x shape no longer matches its 1.12.2 form (descriptor changed, method
     * removed in favour of another API call, or a field replaced by getter/setter logic) to a static hook
     * method on a bridge class. The call or field instruction is rewritten in place to
     * {@code invokestatic hook(receiver?, value?)} in host name space: same instruction length, same stack
     * effect, so branch offsets and stack map frames stay valid. Supports {@code invokevirtual} /
     * {@code invokespecial} / {@code invokeinterface} (rewritten to {@code invokestatic} + two {@code nop}s,
     * keeping its 5-byte length; the pool entry becomes a CONSTANT_Methodref of the hook class) and
     * {@code getfield} / {@code getstatic} / {@code putfield} / {@code putstatic}. Returns
     * {@code {hookClassInternalName, hookMethodName, hookMethodDescriptor}} already in host name space.
     */
    @FunctionalInterface
    public interface HookRedirect {
        /** {@code kind} is {@code "method"}, {@code "get"} or {@code "put"}; owner/name/desc are as written in the source class. */
        String[] map(String kind, String owner, String name, String desc);
    }

    /**
     * Maps a method the legacy class declares itself to the host name it must carry to override a host
     * superclass method ({@code FixedEntityLookHelper.func_75649_a()V} -> {@code LookControl.tick()}), or
     * null to keep the declared name. Gets the declared name, declared descriptor and access flags.
     */
    @FunctionalInterface
    public interface OwnMethodRenamer {
        String map(String name, String desc, int access);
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
        return remap(classBytes, classNameMapper, memberMapper, redirects, null, null);
    }

    /**
     * Full remap: class references, member names, redirected constructors, field-read -> getter redirects
     * and renaming of declared methods that override a host superclass method.
     */
    public static byte[] remap(
            byte[] classBytes,
            UnaryOperator<String> classNameMapper,
            MemberMapper memberMapper,
            ConstructorRedirect redirects,
            FieldGetterRedirect fieldGetters,
            OwnMethodRenamer ownMethods)
            throws IOException {
        return remap(classBytes, classNameMapper, memberMapper, redirects, fieldGetters, ownMethods, null);
    }

    /**
     * Full remap plus {@code hooks}: members whose host shape changed are routed through static hook
     * methods (see {@link HookRedirect}).
     */
    public static byte[] remap(
            byte[] classBytes,
            UnaryOperator<String> classNameMapper,
            MemberMapper memberMapper,
            ConstructorRedirect redirects,
            FieldGetterRedirect fieldGetters,
            OwnMethodRenamer ownMethods,
            HookRedirect hooks)
            throws IOException {
        return remap(classBytes, classNameMapper, null, memberMapper, redirects, fieldGetters, ownMethods, hooks);
    }

    /**
     * Full remap with a separate {@code descriptorMapper} for class names that appear inside descriptors
     * (method/field signatures and reference descriptors) while raw class references keep using
     * {@code classNameMapper}. Used for a Forge type that legacy mods accept as a parameter but host
     * classes do not extend ({@code IForgeRegistryEntry.Impl} in client helper method signatures), where
     * erasing the parameter to {@code Object} avoids a VerifyError without rewriting {@code extends}.
     */
    public static byte[] remap(
            byte[] classBytes,
            UnaryOperator<String> classNameMapper,
            UnaryOperator<String> descriptorMapper,
            MemberMapper memberMapper,
            ConstructorRedirect redirects,
            FieldGetterRedirect fieldGetters,
            OwnMethodRenamer ownMethods,
            HookRedirect hooks)
            throws IOException {
        return remap(classBytes, classNameMapper, descriptorMapper, memberMapper, redirects, fieldGetters, ownMethods, hooks, null);
    }

    /**
     * Full remap plus a {@code superclassRedirect}: returns a replacement internal name for this class's
     * direct superclass (e.g. a legacy 1.12.2 constructor shape of a host class, answered by a shim that
     * extends the host class), or null to keep the normal class mapping.
     */
    public static byte[] remap(
            byte[] classBytes,
            UnaryOperator<String> classNameMapper,
            UnaryOperator<String> descriptorMapper,
            MemberMapper memberMapper,
            ConstructorRedirect redirects,
            FieldGetterRedirect fieldGetters,
            OwnMethodRenamer ownMethods,
            HookRedirect hooks,
            UnaryOperator<String> superclassRedirect)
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
        UnaryOperator<String> safeDesc = descriptorMapper == null ? safe
                : name -> name.equals(ownName) ? name : descriptorMapper.apply(name);

        Map<String, Integer> utf8Index = new HashMap<>();
        for (int i = 1; i < count; i++) {
            if (tags[i] == 1 && !utf8Index.containsKey(utf8[i])) utf8Index.put(utf8[i], i);
        }
        // Entries appended to the pool after the original ones: a String is CONSTANT_Utf8, an int[]{nameIdx, descIdx} is CONSTANT_NameAndType.
        List<Object> appended = new ArrayList<>();
        boolean[] changed = {false};

        // Superclass redirect: point this class's own super_class at a shim without touching the shared
        // CONSTANT_Class entry of the host superclass (all other references keep the host name).
        if (superclassRedirect != null) {
            int superIdx = u2(tail, 4);
            if (superIdx > 0 && superIdx < count && tags[superIdx] == 7) {
                String superInternal = utf8[a[superIdx]];
                if (superInternal != null && !superInternal.equals(ownName)) {
                    String target = superclassRedirect.apply(superInternal);
                    if (target != null && !target.equals(superInternal)) {
                        int newClassIdx = appendClass(target, utf8Index, appended, count);
                        byte[] header = tail.clone();
                        header[4] = (byte) (newClassIdx >>> 8);
                        header[5] = (byte) newClassIdx;
                        tail = header;
                        changed[0] = true;
                    }
                }
            }
        }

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

        // Pre-pass: Fieldrefs whose field name is not remapped to a host field may still be readable through a
        // host getter (field -> getter redirect). Recorded per Fieldref as {getterName, getterDesc}.
        String[][] getterTarget = new String[count][];
        boolean anyGetter = false;
        if (fieldGetters != null) {
            for (int i = 1; i < count; i++) {
                if (tags[i] != 9 || memberName[i] != null) continue; // CONSTANT_Fieldref not renamed to a host field
                String owner = utf8[a[a[i]]];
                int nat = b[i];
                String name = utf8[a[nat]];
                String desc = utf8[b[nat]];
                String[] g = fieldGetters.map(owner, name, desc);
                if (g != null) {
                    getterTarget[i] = g;
                    anyGetter = true;
                }
            }
        }
        int[] getterRef = new int[count]; // Fieldref pool index -> appended Methodref pool index (0 = none)

        // Pre-pass: members the host still has under another shape (changed descriptor / replaced API) that
        // the hook table routes to a static hook method. Only refs the normal rename did not resolve (or a
        // field write the getter redirect cannot cover) are considered.
        String[][] methodHook = new String[count][];
        String[][] fieldHookGet = new String[count][];
        String[][] fieldHookPut = new String[count][];
        boolean anyHook = false;
        if (hooks != null) {
            for (int i = 1; i < count; i++) {
                int tag = tags[i];
                if ((tag != 9 && tag != 10 && tag != 11) || memberName[i] != null) continue;
                String owner = utf8[a[a[i]]];
                int nat = b[i];
                String name = utf8[a[nat]];
                String desc = utf8[b[nat]];
                if (tag != 9) {
                    if ("<init>".equals(name)) continue;
                    String[] h = hooks.map("method", owner, name, desc);
                    if (h != null) {
                        methodHook[i] = h;
                        anyHook = true;
                    }
                } else {
                    if (getterTarget[i] == null) {
                        String[] h = hooks.map("get", owner, name, desc);
                        if (h != null) {
                            fieldHookGet[i] = h;
                            anyHook = true;
                        }
                    }
                    String[] h = hooks.map("put", owner, name, desc);
                    if (h != null) {
                        fieldHookPut[i] = h;
                        anyHook = true;
                    }
                }
            }
        }
        int[] getHookRef = new int[count]; // Fieldref index -> appended hook Methodref for getfield/getstatic
        int[] putHookRef = new int[count]; // Fieldref index -> appended hook Methodref for putfield/putstatic
        boolean[] methodHookCall = new boolean[count]; // Methodref index whose call site becomes invokestatic

        // Pre-pass: constructor calls the redirect maps ({@code <init>} refs). Recorded per Methodref.
        String[] redirectName = new String[count];
        String[] redirectDesc = new String[count];
        String[] redirectOwner = new String[count];
        String[] redirectClass = new String[count];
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
                if (r.length > 2 && r[2] != null) redirectClass[i] = r[2];
                redirectOwner[i] = safe.apply(owner);
            }
        }

        for (int pass = 0; pass < 2; pass++) {
        for (int i = 1; i < count; i++) {
            if (pass == 0 && (tags[i] == 9 || tags[i] == 10 || tags[i] == 11)) continue;
            if (pass == 1 && !(tags[i] == 9 || tags[i] == 10 || tags[i] == 11)) continue;
            switch (tags[i]) {
                case 7 -> { // CONSTANT_Class
                    String name = utf8[a[i]];
                    String mapped = name.startsWith("[") ? rewriteDescriptor(name, safeDesc) : safe.apply(name);
                    if (!mapped.equals(name)) {
                        a[i] = intern(mapped, utf8Index, appended, count);
                        changed[0] = true;
                    }
                }
                case 12 -> { // CONSTANT_NameAndType: descriptor only (the member name is handled per reference)
                    String desc = utf8[b[i]];
                    String mapped = rewriteDescriptor(desc, safeDesc);
                    if (!mapped.equals(desc)) {
                        remappedDesc[i] = mapped;
                        b[i] = intern(mapped, utf8Index, appended, count);
                        changed[0] = true;
                    }
                }
                case 16 -> { // CONSTANT_MethodType
                    String desc = utf8[a[i]];
                    String mapped = rewriteDescriptor(desc, safeDesc);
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
                        if (redirectClass[i] != null) a[i] = appendClass(redirectClass[i], utf8Index, appended, count);
                        redirected[i] = true;
                        changed[0] = true;
                        break;
                    }
                    if ((tags[i] == 10 || tags[i] == 11) && methodHook[i] != null) {
                        // Method call -> invokestatic hook(receiver?, args...): rewrite the Methodref/InterfaceMethodref
                        // to a CONSTANT_Methodref of the hook class and patch the call opcode to invokestatic below
                        // (invokeinterface becomes invokestatic + two nops, keeping the 5-byte length).
                        int nameIdx = intern(methodHook[i][1], utf8Index, appended, count);
                        int descIdx = intern(methodHook[i][2], utf8Index, appended, count);
                        a[i] = appendClass(methodHook[i][0], utf8Index, appended, count);
                        b[i] = appendNameAndType(nameIdx, descIdx, appended, count);
                        tags[i] = 10; // the hook is a static method on a class: must be CONSTANT_Methodref
                        methodHookCall[i] = true;
                        changed[0] = true;
                        break;
                    }
                    if (tags[i] == 9 && (getterTarget[i] != null || fieldHookGet[i] != null || fieldHookPut[i] != null)) {
                        // Fieldref -> appended Methodref(getter or hook); the Fieldref itself stays intact for
                        // any access kind that has no redirect.
                        if (getterTarget[i] != null) {
                            int nameIdx = intern(getterTarget[i][0], utf8Index, appended, count);
                            int descIdx = intern(getterTarget[i][1], utf8Index, appended, count);
                            int natIdx = appendNameAndType(nameIdx, descIdx, appended, count);
                            getterRef[i] = count + appended.size();
                            appended.add(new Ref(a[i], natIdx));
                        }
                        if (fieldHookGet[i] != null) {
                            getHookRef[i] = appendHookRef(fieldHookGet[i], utf8Index, appended, count);
                        }
                        if (fieldHookPut[i] != null) {
                            putHookRef[i] = appendHookRef(fieldHookPut[i], utf8Index, appended, count);
                        }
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
            String mapped = rewriteDescriptor(desc, safeDesc);
            if (!mapped.equals(desc)) {
                ownDescriptor[off] = intern(mapped, utf8Index, appended, count);
                patched[0] = true;
            }
        }

        // Methods this class declares that override a host superclass method: rename the declaration itself
        // (method_info name_index -> appended Utf8) so the JVM treats it as the override.
        Map<Integer, Integer> ownMethodNames = new java.util.LinkedHashMap<>();
        if (ownMethods != null) {
            for (int[] header : ownMethodHeaders(tail)) {
                int access = header[0];
                int nameOff = header[1];
                int descOff = header[2];
                int nameIdx = u2(tail, nameOff);
                int descIdx = u2(tail, descOff);
                if (nameIdx <= 0 || nameIdx >= count || tags[nameIdx] != 1) continue;
                if (descIdx <= 0 || descIdx >= count || tags[descIdx] != 1) continue;
                String renamed = ownMethods.map(utf8[nameIdx], utf8[descIdx], access);
                if (renamed != null && !renamed.equals(utf8[nameIdx])) {
                    ownMethodNames.put(nameOff, intern(renamed, utf8Index, appended, count));
                    patched[0] = true;
                }
            }
        }

        // Redirected constructors: in every method's Code attribute turn `new X; dup; args; invokespecial
        // X.<init>` into `nop nop nop; nop; args; invokestatic factory`. Every patched instruction keeps its
        // position and byte length, so branch offsets, line numbers and exception tables stay valid; branch
        // targets inside the argument region (ternary arguments) lose the uninitialized entries from their
        // StackMapTable frames, and when that attribute grows the tail is re-assembled.
        boolean anyRedirected = false;
        for (int i = 1; i < count && !anyRedirected; i++) anyRedirected = redirected[i];
        byte[] workTail = tail;
        if (patched[0]) {
            workTail = tail.clone();
            for (Map.Entry<Integer, Integer> e : ownMethodNames.entrySet()) {
                int off = e.getKey();
                if (off + 2 > workTail.length) continue;
                workTail[off] = (byte) (e.getValue() >> 8);
                workTail[off + 1] = (byte) (int) e.getValue();
            }
            for (int off = 0; off < ownDescriptor.length - 1; off++) {
                if (ownDescriptor[off] == 0) continue;
                workTail[off] = (byte) (ownDescriptor[off] >> 8);
                workTail[off + 1] = (byte) ownDescriptor[off];
            }
        }
        // Constant pool view after the rewrite pass: original Utf8 entries + the Utf8 entries appended above.
        String[] poolUtf8 = null;
        if (anyRedirected || anyGetter || anyHook) {
            poolUtf8 = new String[count + appended.size()];
            System.arraycopy(utf8, 0, poolUtf8, 0, count);
            for (int k = 0; k < appended.size(); k++) {
                if (appended.get(k) instanceof String str) poolUtf8[count + k] = str;
            }
        }
        if (anyRedirected) {
            java.util.Set<String> owners = new java.util.HashSet<>();
            for (int i = 1; i < count; i++) {
                if (redirected[i]) owners.add(redirectOwner[i]);
            }
            workTail = rewriteRedirectedConstructors(workTail, poolUtf8, tags, a, b, redirected, redirectOwner, owners);
        }
        if (anyGetter || anyHook) {
            workTail = patchMemberHooks(workTail, poolUtf8, getterRef, getHookRef, putHookRef, methodHookCall);
        }

        if (!changed[0] && !patched[0] && workTail == tail) return classBytes;
        tail = workTail;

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
            } else if (entry instanceof Ref ref) {
                out.writeByte(10); // CONSTANT_Methodref
                out.writeShort(ref.classIdx);
                out.writeShort(ref.natIdx);
            } else if (entry instanceof Cls cls) {
                out.writeByte(7); // CONSTANT_Class
                out.writeShort(cls.nameIdx);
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

    private static int s2(byte[] bytes, int off) {
        return (short) (((bytes[off] & 0xff) << 8) | (bytes[off + 1] & 0xff));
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

    /** One redirected construction site in a method's code: {@code new} at {@code newPc} (+ optional {@code dup}) feeding {@code invokespecial} at {@code initPc}. */
    private record RedirectSite(int newPc, int initPc, boolean dup) {}

    /**
     * Structure-level rewrite of the post-pool tail (access flags, this/super, interfaces, fields, methods,
     * class attributes): every method's {@code Code} attribute that contains redirected construction sites is
     * rebuilt. Fields, non-Code attributes and Code attributes without sites are copied verbatim; a method
     * whose Code attribute grows does not shift anything else because every attribute carries its own length.
     */
    private static byte[] rewriteRedirectedConstructors(byte[] tail, String[] poolUtf8, int[] tags, int[] a, int[] b,
            boolean[] redirected, String[] redirectOwner, java.util.Set<String> owners) {
        if (tail.length < 8) return tail;
        int q = skipFieldsOnly(tail, 8 + 2 * u2(tail, 6));
        if (q < 0 || q + 2 > tail.length) return tail;
        int methodsStart = q;
        int methods = u2(tail, q);
        q += 2;
        ByteArrayOutputStream out = new ByteArrayOutputStream(tail.length + 256);
        out.write(tail, 0, methodsStart + 2);
        boolean any = false;
        for (int m = 0; m < methods; m++) {
            if (q + 8 > tail.length) return tail;
            int attributes = u2(tail, q + 6);
            out.write(tail, q, 8);
            q += 8;
            for (int k = 0; k < attributes; k++) {
                if (q + 6 > tail.length) return tail;
                int nameIdx = u2(tail, q);
                long length = u4(tail, q + 2);
                if (length > tail.length - q - 6) return tail;
                String name = nameIdx > 0 && nameIdx < poolUtf8.length ? poolUtf8[nameIdx] : null;
                if ("Code".equals(name) && length >= 8) {
                    byte[] rebuilt = rewriteCode(tail, q + 6, (int) length, poolUtf8, tags, a, b, redirected, redirectOwner, owners);
                    if (rebuilt != null) {
                        out.write(tail, q, 2);
                        writeU4(out, rebuilt.length);
                        out.write(rebuilt, 0, rebuilt.length);
                        q += 6 + (int) length;
                        any = true;
                        continue;
                    }
                }
                out.write(tail, q, 6 + (int) length);
                q += 6 + (int) length;
            }
        }
        if (q > tail.length) return tail;
        out.write(tail, q, tail.length - q);
        return any ? out.toByteArray() : tail;
    }

    /**
     * Rewrites one {@code Code} attribute body ({@code body} = offset of {@code max_stack}, {@code length} =
     * attribute_length): patches the code array in place (same length), keeps exception table / LineNumberTable /
     * LocalVariableTable verbatim and rewrites {@code StackMapTable} through {@link #patchStackMapTable}.
     * Returns null when the attribute holds no redirectable construction.
     */
    private static byte[] rewriteCode(byte[] tail, int body, int length, String[] poolUtf8, int[] tags, int[] a, int[] b,
            boolean[] redirected, String[] redirectOwner, java.util.Set<String> owners) {
        if (length < 12 || body + length > tail.length) return null;
        int codeLen = (int) u4(tail, body + 4);
        if (codeLen <= 0 || 8L + codeLen + 4 > length) return null;
        int codeStart = body + 8;
        byte[] code = new byte[codeLen];
        System.arraycopy(tail, codeStart, code, 0, codeLen);
        List<RedirectSite> sites = findRedirectSites(code, codeLen, poolUtf8, tags, a, b, redirected, redirectOwner, owners);
        if (sites.isEmpty()) return null;
        for (RedirectSite site : sites) {
            code[site.newPc()] = 0;
            code[site.newPc() + 1] = 0;
            code[site.newPc() + 2] = 0;
            if (site.dup()) code[site.newPc() + 3] = 0;
            code[site.initPc()] = (byte) OP_INVOKESTATIC;
        }
        int afterCode = codeStart + codeLen;
        int excLen = u2(tail, afterCode);
        int excEnd = afterCode + 2 + excLen * 8;
        if (excEnd + 2 > body + length) return null;
        int attrCount = u2(tail, excEnd);
        ByteArrayOutputStream out = new ByteArrayOutputStream(length + 64);
        out.write(tail, body, 8);
        out.write(code, 0, codeLen);
        out.write(tail, afterCode, excEnd - afterCode);
        writeU2(out, attrCount);
        int p = excEnd + 2;
        int end = body + length;
        for (int k = 0; k < attrCount; k++) {
            if (p + 6 > end) return null;
            int nameIdx = u2(tail, p);
            long alen = u4(tail, p + 2);
            if (alen > end - p - 6) return null;
            String name = nameIdx > 0 && nameIdx < poolUtf8.length ? poolUtf8[nameIdx] : null;
            if ("StackMapTable".equals(name)) {
                byte[] info = new byte[(int) alen];
                System.arraycopy(tail, p + 6, info, 0, info.length);
                byte[] patched = patchStackMapTable(info, sites);
                if (patched != null) {
                    writeU2(out, nameIdx);
                    writeU4(out, patched.length);
                    out.write(patched, 0, patched.length);
                    p += 6 + (int) alen;
                    continue;
                }
            }
            out.write(tail, p, 6 + (int) alen);
            p += 6 + (int) alen;
        }
        if (p != end) return null;
        return out.toByteArray();
    }

    /**
     * Finds redirectable construction sites in one code array: a {@code new X} (X a redirected owner, optional
     * {@code dup} right after it) whose argument code reaches an {@code invokespecial X.<init>} of a redirected
     * Methodref. The argument code may branch, but only forward (ternary, short-circuit, switch on an argument):
     * back edges, another {@code new}, a return/throw, a {@code jsr}/switch target outside the region or a
     * different constructor call abort the site. The scan is an abstract walk from the instruction after the
     * {@code new}; every instruction between the {@code new} and the constructor call is argument code.
     */
    private static List<RedirectSite> findRedirectSites(byte[] code, int codeLen, String[] poolUtf8, int[] tags, int[] a, int[] b,
            boolean[] redirected, String[] redirectOwner, java.util.Set<String> owners) {
        List<RedirectSite> sites = new ArrayList<>();
        int[] indexAt = new int[codeLen + 1];
        java.util.Arrays.fill(indexAt, -1);
        int[] ops = new int[codeLen];
        int[] lens = new int[codeLen];
        List<Integer> insnPcs = new ArrayList<>();
        int pc = 0;
        while (pc < codeLen) {
            int op = code[pc] & 0xff;
            int len = instructionLength(code, 0, pc, codeLen);
            if (len <= 0) break;
            indexAt[pc] = pc;
            ops[pc] = op;
            lens[pc] = len;
            insnPcs.add(pc);
            pc += len;
        }
        for (int insnIndex = 0; insnIndex < insnPcs.size(); insnIndex++) {
            pc = insnPcs.get(insnIndex);
            if (ops[pc] != OP_NEW || lens[pc] != 3) continue;
            int classIdx = u2(code, pc + 1);
            if (classIdx <= 0 || classIdx >= tags.length || tags[classIdx] != 7) continue;
            int utf8Idx = a[classIdx];
            if (utf8Idx <= 0 || utf8Idx >= poolUtf8.length || poolUtf8[utf8Idx] == null) continue;
            String newClass = poolUtf8[utf8Idx];
            if (!owners.contains(newClass)) continue;
            int newPc = pc;
            int next = newPc + 3;
            boolean dup = next < codeLen && (code[next] & 0xff) == OP_DUP;
            if (dup) next++;
            if (next >= codeLen || indexAt[next] < 0) continue;

            boolean[] seen = new boolean[codeLen + 1];
            java.util.ArrayDeque<Integer> work = new java.util.ArrayDeque<>();
            List<Integer> targets = new ArrayList<>();
            work.push(next);
            int initPc = -1;
            boolean bad = false;
            while (!work.isEmpty() && !bad) {
                int ipc = work.pop();
                if (ipc <= newPc || ipc >= codeLen || indexAt[ipc] < 0 || seen[ipc]) continue;
                seen[ipc] = true;
                int op = ops[ipc];
                int len = lens[ipc];
                if (op == OP_INVOKESPECIAL) {
                    int ref = u2(code, ipc + 1);
                    if (ref > 0 && ref < redirected.length && redirected[ref] && newClass.equals(redirectOwner[ref])) {
                        initPc = ipc;
                        continue;
                    }
                    if (ref > 0 && ref < b.length && b[ref] > 0 && b[ref] < poolUtf8.length) {
                        int natName = a[b[ref]];
                        if (natName > 0 && natName < poolUtf8.length && "<init>".equals(poolUtf8[natName])) {
                            // A constructor call of another class is a nested `new Y; ...; invokespecial Y.<init>`
                            // inside the argument expression (e.g. `new ResourceLocation("a" + x)`). Nested
                            // constructions of redirected classes are rejected at their `new`; other classes stay.
                            work.push(ipc + len);
                            continue;
                        }
                    }
                    work.push(ipc + len); // private/super method call: not a construction, keep scanning
                    continue;
                }
                if (op == OP_NEW) {
                    int nestedClassIdx = u2(code, ipc + 1);
                    if (nestedClassIdx <= 0 || nestedClassIdx >= tags.length || tags[nestedClassIdx] != 7) {
                        bad = true;
                        break;
                    }
                    int nestedUtf8 = a[nestedClassIdx];
                    if (nestedUtf8 <= 0 || nestedUtf8 >= poolUtf8.length || poolUtf8[nestedUtf8] == null
                            || owners.contains(poolUtf8[nestedUtf8])) {
                        bad = true;
                        break;
                    }
                    work.push(ipc + len);
                    continue;
                }
                if (op == 0xbf || (op >= 0xac && op <= 0xb1) || op == 0xa9 || op == 0xa8 || op == 0xc9) {
                    bad = true;
                    break;
                }
                if ((op >= 0x99 && op <= 0xa7) || op == 0xc6 || op == 0xc7) {
                    int t = ipc + s2(code, ipc + 1);
                    if (t <= newPc || t >= codeLen) {
                        bad = true;
                        break;
                    }
                    targets.add(t);
                    work.push(t);
                    if (op != 0xa7) work.push(ipc + len);
                    continue;
                }
                if (op == 0xaa || op == 0xab) { // tableswitch / lookupswitch
                    int p = ipc + 1 + ((4 - ((ipc + 1) % 4)) % 4);
                    int swEnd = ipc + len;
                    int[] swTargets;
                    if (op == 0xaa) {
                        if (p + 12 > swEnd) {
                            bad = true;
                            break;
                        }
                        int low = s4(code, p + 4);
                        int high = s4(code, p + 8);
                        if (high < low || (long) p + 12 + 4L * ((long) high - low + 1) > swEnd) {
                            bad = true;
                            break;
                        }
                        int n = high - low + 1;
                        swTargets = new int[n + 1];
                        swTargets[0] = ipc + s4(code, p);
                        for (int t = 0; t < n; t++) swTargets[t + 1] = ipc + s4(code, p + 12 + 4 * t);
                    } else {
                        if (p + 8 > swEnd) {
                            bad = true;
                            break;
                        }
                        int np = s4(code, p + 4);
                        if (np < 0 || (long) p + 8 + 8L * np > swEnd) {
                            bad = true;
                            break;
                        }
                        swTargets = new int[np + 1];
                        swTargets[0] = ipc + s4(code, p);
                        for (int t = 0; t < np; t++) swTargets[t + 1] = ipc + s4(code, p + 8 + 8 * t + 4);
                    }
                    for (int t : swTargets) {
                        if (t <= newPc || t >= codeLen || indexAt[t] < 0) {
                            bad = true;
                            break;
                        }
                        targets.add(t);
                        work.push(t);
                    }
                    if (bad) break;
                    continue;
                }
                work.push(ipc + len);
            }
            if (bad || initPc < 0) continue;
            for (int t : targets) {
                if (t > initPc) {
                    bad = true;
                    break;
                }
            }
            if (bad) continue;
            sites.add(new RedirectSite(newPc, initPc, dup));
        }
        return sites;
    }

    /**
     * Rewrites the {@code StackMapTable} of a method whose argument regions were redirected. Frames whose
     * offset falls inside a site's argument region ({@code newPc < offset <= initPc}) and whose stack starts
     * with the {@code uninitialized(newPc)} entries of that site (one, or two with a {@code dup}) drop those
     * entries: a full frame is re-emitted as a full frame with the remaining stack, a
     * {@code same_locals_1_stack_item} frame whose single item was the uninitialized value becomes a
     * {@code same_frame}. Everything else (locals, other frames, offsets) is copied verbatim.
     *
     * @return the new attribute info, or null when no frame changed (or the table is not understood)
     */
    private static byte[] patchStackMapTable(byte[] smt, List<RedirectSite> sites) {
        if (smt.length < 2) return null;
        int n = u2(smt, 0);
        ByteArrayOutputStream out = new ByteArrayOutputStream(smt.length + 16);
        writeU2(out, n);
        int p = 2;
        int prevOffset = -1;
        boolean changed = false;
        for (int f = 0; f < n; f++) {
            if (p >= smt.length) return null;
            int start = p;
            int ft = smt[p++] & 0xff;
            int delta;
            int variant; // 0 same, 1 stack1, 2 stack1_ext, 3 chop, 4 same_ext, 5 append, 6 full
            int localsStart = -1;
            int localsEnd = -1;
            int nLocals = 0;
            List<int[]> stack = new ArrayList<>();
            if (ft <= 63) {
                delta = ft;
                variant = 0;
            } else if (ft <= 127) {
                delta = ft - 64;
                variant = 1;
                p = readTypeInfos(smt, p, 1, stack);
                if (p < 0) return null;
            } else if (ft == 247) {
                if (p + 2 > smt.length) return null;
                delta = u2(smt, p);
                p += 2;
                variant = 2;
                p = readTypeInfos(smt, p, 1, stack);
                if (p < 0) return null;
            } else if (ft >= 248 && ft <= 250) {
                if (p + 2 > smt.length) return null;
                delta = u2(smt, p);
                p += 2;
                variant = 3;
            } else if (ft == 251) {
                if (p + 2 > smt.length) return null;
                delta = u2(smt, p);
                p += 2;
                variant = 4;
            } else if (ft >= 252 && ft <= 254) {
                if (p + 2 > smt.length) return null;
                delta = u2(smt, p);
                p += 2;
                variant = 5;
                p = readTypeInfos(smt, p, ft - 251, new ArrayList<>());
                if (p < 0) return null;
            } else if (ft == 255) {
                if (p + 4 > smt.length) return null;
                delta = u2(smt, p);
                p += 2;
                variant = 6;
                nLocals = u2(smt, p);
                p += 2;
                localsStart = p;
                p = readTypeInfos(smt, p, nLocals, new ArrayList<>());
                if (p < 0) return null;
                localsEnd = p;
                if (p + 2 > smt.length) return null;
                int nStack = u2(smt, p);
                p += 2;
                p = readTypeInfos(smt, p, nStack, stack);
                if (p < 0) return null;
            } else {
                return null;
            }
            int end = p;
            int frameOffset = prevOffset < 0 ? delta : prevOffset + delta + 1;
            prevOffset = frameOffset;
            RedirectSite hit = null;
            for (RedirectSite site : sites) {
                if (frameOffset > site.newPc() && frameOffset <= site.initPc()) {
                    hit = site;
                    break;
                }
            }
            if (hit != null) {
                // The uninitialized value(s) of this site sit somewhere in the stack: values evaluated
                // before the `new` (a receiver, earlier arguments) are below them, argument values above.
                int k = hit.dup() ? 2 : 1;
                int at = -1;
                for (int i = 0; i + k <= stack.size() && at < 0; i++) {
                    boolean match = true;
                    for (int j = 0; j < k; j++) {
                        int[] ti = stack.get(i + j);
                        if (ti[0] != 8 || ti[1] != hit.newPc()) {
                            match = false;
                            break;
                        }
                    }
                    if (match) at = i;
                }
                if (at >= 0) {
                    int remaining = stack.size() - k;
                    if (variant == 1 || variant == 2) {
                        if (delta <= 63) {
                            out.write(delta);
                        } else {
                            out.write(251);
                            writeU2(out, delta);
                        }
                        changed = true;
                        continue;
                    }
                    if (variant == 6) {
                        out.write(255);
                        writeU2(out, delta);
                        writeU2(out, nLocals);
                        out.write(smt, localsStart, localsEnd - localsStart);
                        writeU2(out, remaining);
                        for (int i = 0; i < stack.size(); i++) {
                            if (i >= at && i < at + k) continue;
                            int[] ti = stack.get(i);
                            out.write(smt, ti[2], ti[3]);
                        }
                        changed = true;
                        continue;
                    }
                }
            }
            out.write(smt, start, end - start);
        }
        if (p != smt.length) return null;
        return changed ? out.toByteArray() : null;
    }

    /** Reads {@code count} verification_type_info structures into {@code out} as {tag, extra, rawStart, rawLen}; returns the new offset or -1. */
    private static int readTypeInfos(byte[] b, int p, int count, List<int[]> out) {
        for (int i = 0; i < count; i++) {
            if (p >= b.length) return -1;
            int start = p;
            int tag = b[p++] & 0xff;
            int extra = 0;
            if (tag == 7 || tag == 8) {
                if (p + 2 > b.length) return -1;
                extra = u2(b, p);
                p += 2;
            } else if (tag > 8) {
                return -1;
            }
            out.add(new int[]{tag, extra, start, p - start});
        }
        return p;
    }

    private static void writeU2(ByteArrayOutputStream out, int v) {
        out.write((v >> 8) & 0xff);
        out.write(v & 0xff);
    }

    private static void writeU4(ByteArrayOutputStream out, long v) {
        out.write((int) ((v >> 24) & 0xff));
        out.write((int) ((v >> 16) & 0xff));
        out.write((int) ((v >> 8) & 0xff));
        out.write((int) (v & 0xff));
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

    /** Appended CONSTANT_Methodref entry: {@code class_index}, {@code name_and_type_index}. */
    private record Ref(int classIdx, int natIdx) {}

    /** Appended CONSTANT_Class entry: {@code name_index}. */
    private record Cls(int nameIdx) {}

    /** Appends (or reuses) a CONSTANT_Class for {@code internalName}; returns its pool index. */
    private static int appendClass(String internalName, Map<String, Integer> utf8Index, List<Object> appended, int count) {
        int nameIdx = intern(internalName, utf8Index, appended, count);
        int index = count + appended.size();
        appended.add(new Cls(nameIdx));
        return index;
    }

    /**
     * Appends a CONSTANT_Methodref for a hook {@code {hookClass, hookName, hookDesc}} (already in host name
     * space); returns its pool index. The hookClass string is written verbatim (never run through the class
     * mapper again).
     */
    private static int appendHookRef(String[] hook, Map<String, Integer> utf8Index, List<Object> appended, int count) {
        int clsIdx = appendClass(hook[0], utf8Index, appended, count);
        int nameIdx = intern(hook[1], utf8Index, appended, count);
        int descIdx = intern(hook[2], utf8Index, appended, count);
        int natIdx = appendNameAndType(nameIdx, descIdx, appended, count);
        int refIdx = count + appended.size();
        appended.add(new Ref(clsIdx, natIdx));
        return refIdx;
    }

    /** Headers of the methods {@code tail} declares: each {@code {access_flags, name_index offset, descriptor_index offset}}. */
    private static List<int[]> ownMethodHeaders(byte[] tail) {
        List<int[]> out = new ArrayList<>();
        if (tail.length < 10) return out;
        int p = skipFieldsOnly(tail, 8 + 2 * u2(tail, 6));
        if (p < 0 || p + 2 > tail.length) return out;
        int methods = u2(tail, p);
        p += 2;
        for (int m = 0; m < methods; m++) {
            if (p + 8 > tail.length) return out;
            out.add(new int[]{u2(tail, p), p + 2, p + 4});
            int attributes = u2(tail, p + 6);
            p += 8;
            for (int k = 0; k < attributes; k++) {
                if (p + 6 > tail.length) return out;
                long length = u4(tail, p + 2);
                if (length > tail.length - p - 6) return out;
                p += 6 + (int) length;
            }
        }
        return out;
    }

    /**
     * In-place member redirects inside every method's {@code Code} attribute. All patched instructions keep
     * their byte length and their stack effect, so branch offsets, exception tables, line numbers and stack
     * map frames stay valid:
     * <ul>
     *   <li>field read with a getter redirect: {@code getfield}/{@code getstatic} -> {@code invokevirtual}/
     *       {@code invokestatic} of the appended getter Methodref;</li>
     *   <li>field get / put with a hook: {@code getfield}/{@code getstatic}/{@code putfield}/{@code putstatic}
     *       -> {@code invokestatic} of the appended hook Methodref;</li>
     *   <li>method call with a hook: {@code invokevirtual}/{@code invokespecial} -> {@code invokestatic} of the
     *       same Methodref (already rewritten to the hook class).</li>
     * </ul>
     * Returns the same array when nothing matched.
     */
    private static byte[] patchMemberHooks(byte[] tail, String[] poolUtf8, int[] getterRef, int[] getHookRef,
            int[] putHookRef, boolean[] methodHookCall) {
        if (tail.length < 10) return tail;
        int q = skipFieldsOnly(tail, 8 + 2 * u2(tail, 6));
        if (q < 0 || q + 2 > tail.length) return tail;
        int methods = u2(tail, q);
        q += 2;
        byte[] out = null;
        for (int m = 0; m < methods; m++) {
            if (q + 8 > tail.length) return tail;
            int attributes = u2(tail, q + 6);
            q += 8;
            for (int k = 0; k < attributes; k++) {
                if (q + 6 > tail.length) return tail;
                long length = u4(tail, q + 2);
                if (length > tail.length - q - 6) return tail;
                int nameIdx = u2(tail, q);
                String attrName = nameIdx > 0 && nameIdx < poolUtf8.length ? poolUtf8[nameIdx] : null;
                int body = q + 6;
                if ("Code".equals(attrName) && length >= 12) {
                    int codeLen = (int) u4(tail, body + 4);
                    if (codeLen > 0 && 8L + codeLen <= length) {
                        int codeStart = body + 8;
                        int pc = 0;
                        while (pc < codeLen) {
                            int len = instructionLength(tail, codeStart, pc, codeLen);
                            if (len <= 0) break;
                            int op = tail[codeStart + pc] & 0xff;
                            if (len == 3 && (op == 0xb4 || op == 0xb2 || op == 0xb5 || op == 0xb3
                                    || op == 0xb6 || op == 0xb7)) {
                                int ref = u2(tail, codeStart + pc + 1);
                                int newOp = -1;
                                int newRef = 0;
                                if (op == 0xb4 || op == 0xb2) {
                                    if (ref > 0 && ref < getterRef.length && getterRef[ref] != 0) {
                                        newOp = op == 0xb4 ? 0xb6 : 0xb8;
                                        newRef = getterRef[ref];
                                    } else if (ref > 0 && ref < getHookRef.length && getHookRef[ref] != 0) {
                                        newOp = 0xb8;
                                        newRef = getHookRef[ref];
                                    }
                                } else if (op == 0xb5 || op == 0xb3) {
                                    if (ref > 0 && ref < putHookRef.length && putHookRef[ref] != 0) {
                                        newOp = 0xb8;
                                        newRef = putHookRef[ref];
                                    }
                                } else if (ref > 0 && ref < methodHookCall.length && methodHookCall[ref]) {
                                    newOp = 0xb8;
                                }
                                if (newOp >= 0) {
                                    if (out == null) out = tail.clone();
                                    out[codeStart + pc] = (byte) newOp;
                                    if (newRef != 0) {
                                        out[codeStart + pc + 1] = (byte) (newRef >> 8);
                                        out[codeStart + pc + 2] = (byte) newRef;
                                    }
                                }
                            }
                            // invokeinterface (5 bytes: opcode, index, count, 0) -> invokestatic + two nops,
                            // same length and stack effect (the hook takes the receiver as its first parameter).
                            if (op == 0xb9 && len == 5) {
                                int ref = u2(tail, codeStart + pc + 1);
                                if (ref > 0 && ref < methodHookCall.length && methodHookCall[ref]) {
                                    if (out == null) out = tail.clone();
                                    out[codeStart + pc] = (byte) 0xb8;
                                    out[codeStart + pc + 3] = 0;
                                    out[codeStart + pc + 4] = 0;
                                }
                            }
                            pc += len;
                        }
                    }
                }
                q += 6 + (int) length;
            }
        }
        return out != null ? out : tail;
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
     * Internal name of the superclass {@code classBytes} extends, as written in the source class (e.g.
     * {@code net/minecraft/entity/ai/EntityLookHelper} for a 1.12.2 mod class), or null for
     * {@code java/lang/Object} / unreadable input. Used to resolve members the class inherits from a
     * Minecraft superclass but references through its own name.
     */
    public static String superName(byte[] classBytes) {
        try {
            PoolView pool = PoolView.read(classBytes, true);
            if (pool == null || pool.tail.length < 8) return null;
            int idx = u2(pool.tail, 4);
            if (idx <= 0 || idx >= pool.count) return null;
            return pool.utf8[pool.className[idx]];
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Names of the methods (and constructors) {@code classBytes} itself declares; empty for unreadable input. */
    public static Set<String> declaredMethodNames(byte[] classBytes) {
        Set<String> names = new HashSet<>();
        PoolView pool = PoolView.read(classBytes, false);
        if (pool == null || pool.tail.length < 10) return names;
        byte[] tail = pool.tail;
        int p = 8 + 2 * u2(tail, 6);
        p = skipFieldsOnly(tail, p);
        if (p < 0 || p + 2 > tail.length) return names;
        int methods = u2(tail, p);
        p += 2;
        for (int m = 0; m < methods; m++) {
            if (p + 8 > tail.length) return names;
            int nameIdx = u2(tail, p + 2);
            if (nameIdx > 0 && nameIdx < pool.count) names.add(pool.utf8[nameIdx]);
            int attributes = u2(tail, p + 6);
            p += 8;
            for (int k = 0; k < attributes; k++) {
                if (p + 6 > tail.length) return names;
                long length = u4(tail, p + 2);
                if (length > tail.length - p - 6) return names;
                p += 6 + (int) length;
            }
        }
        return names;
    }

    /** Constant-pool view (Utf8 strings + CONSTANT_Class name indexes + the post-pool tail) of a class file. */
    private static final class PoolView {
        final int count;
        final String[] utf8;
        final int[] className;
        final byte[] tail;

        private PoolView(int count, String[] utf8, int[] className, byte[] tail) {
            this.count = count;
            this.utf8 = utf8;
            this.className = className;
            this.tail = tail;
        }

        static PoolView read(byte[] classBytes, boolean classesOnly) {
            try {
                DataInputStream in = new DataInputStream(new ByteArrayInputStream(classBytes));
                if (in.readInt() != 0xCAFEBABE) return null;
                in.readUnsignedShort();
                in.readUnsignedShort();
                int count = in.readUnsignedShort();
                String[] utf8 = new String[count];
                int[] className = new int[count];
                for (int i = 1; i < count; i++) {
                    int tag = in.readUnsignedByte();
                    switch (tag) {
                        case 1 -> utf8[i] = in.readUTF();
                        case 3, 4 -> in.skipBytes(4);
                        case 5, 6 -> {
                            in.skipBytes(8);
                            i++;
                        }
                        case 7 -> className[i] = in.readUnsignedShort();
                        case 8, 16, 19, 20 -> in.skipBytes(2);
                        case 9, 10, 11, 12, 17, 18 -> in.skipBytes(4);
                        case 15 -> in.skipBytes(3);
                        default -> {
                            return null;
                        }
                    }
                }
                return new PoolView(count, utf8, className, in.readAllBytes());
            } catch (IOException e) {
                return null;
            }
        }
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