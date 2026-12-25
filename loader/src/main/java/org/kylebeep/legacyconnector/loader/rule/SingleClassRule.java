package org.kylebeep.legacyconnector.loader.rule;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The single class rule: every class has one canonical internal name, and every version's spelling of it
 * (notch name, MCP name, SRG-era name, Mojang name, a moved package, a dropped class's stand-in source
 * name) is an alias of that one name.
 *
 * <p>The rule is built once from the bundled class-level tables (see {@link ClassRuleSources}) and is
 * immutable afterwards. It knows one resolution step: <b>alias -> canonical</b>. The other leg, canonical
 * -> the name the running mod loader resolves, is the {@link HostBinding}.</p>
 *
 * <p>Identity is transitive (union-find over rename rows) and, past that, by canonical name within one era: two
 * components of the same era whose newest alias carries the same name are the same class seen across a gap
 * in the rename tables (1.5.2 {@code net/minecraft/pathfinding/Path} and 1.12.2
 * {@code net/minecraft/pathfinding/Path}, whose {@code PathEntity} stage has no table row; 1.16.5
 * {@code LanguageInfo} and 1.20.1 {@code LanguageInfo}). A legacy name and a modern name that happen to
 * coincide stay apart. The canonical name is the name of the newest alias (ties: a packaged name over a
 * bare notch name, then lexicographic); the identity remembers the version of that alias as its anchor.</p>
 */
public final class SingleClassRule {
    /** One class identity: the canonical name and every (version, name) alias that names it. */
    public static final class Identity {
        private final String canonical;
        private final String anchorVersion;
        private final boolean modernEra;
        private final List<String> aliases;
        private final Map<String, String> nameByVersion;

        Identity(String canonical, String anchorVersion, boolean modernEra, List<String> aliases, Map<String, String> nameByVersion) {
            this.canonical = canonical;
            this.anchorVersion = anchorVersion;
            this.modernEra = modernEra;
            this.aliases = List.copyOf(aliases);
            this.nameByVersion = Map.copyOf(nameByVersion);
        }

        /** The single canonical internal name of the class. */
        public String canonical() {
            return canonical;
        }

        /** The version whose alias is the canonical name (the newest version that names the class). */
        public String anchorVersion() {
            return anchorVersion;
        }

        /** True when any alias is named in the Mojang era (1.13.2 or later). */
        public boolean modernEra() {
            return modernEra;
        }

        /** Every alias of the class, as {@code version:name}, sorted. */
        public List<String> aliases() {
            return aliases;
        }

        /**
         * The class name in {@code version} as the rule knows it (preferring a packaged name over a bare
         * notch name when the version has both), or null when {@code version} is not one of its aliases.
         */
        public String aliasAt(String version) {
            return nameByVersion.get(version);
        }

        @Override
        public String toString() {
            return canonical + " [" + anchorVersion + ", " + aliases.size() + " aliases]";
        }
    }

    private final Map<String, String> canonicalByAlias;
    private final Map<String, Identity> identities;

    private SingleClassRule(Map<String, String> canonicalByAlias, Map<String, Identity> identities) {
        this.canonicalByAlias = canonicalByAlias;
        this.identities = identities;
    }

    /** Key of the alias (version, internal name) in the alias index. */
    static String key(String version, String name) {
        return version + '\t' + name;
    }

    /**
     * The canonical name of a class written as {@code name} (internal, slash) in {@code version}. A class
     * no rule row names is its own canonical name: the identity alias.
     */
    public String canonicalOf(String version, String name) {
        String canonical = canonicalByAlias.get(key(version, name));
        return canonical != null ? canonical : name;
    }

    /** True when some rule row names (version, name). */
    public boolean knows(String version, String name) {
        return canonicalByAlias.containsKey(key(version, name));
    }

    /** The identity of a canonical class name, or null when no rule row names that class. */
    public Identity identityOf(String canonical) {
        return identities.get(canonical);
    }

    /** The identity of a class written as {@code name} in {@code version}, or null for the identity alias. */
    public Identity identityOf(String version, String name) {
        return identities.get(canonicalOf(version, name));
    }

    /** Every identity, sorted by canonical name. */
    public List<Identity> identities() {
        List<Identity> out = new ArrayList<>(identities.values());
        out.sort(Comparator.comparing(Identity::canonical));
        return out;
    }

    /** Number of class identities (excluding the identity alias of unnamed classes). */
    public int classCount() {
        return identities.size();
    }

    /** Number of (version, name) aliases that appear in a rule row. */
    public int aliasCount() {
        return canonicalByAlias.size();
    }

    public static Builder builder() {
        return new Builder();
    }

    /** Collects rename rows and turns them into identities. Not thread-safe; build once at load. */
    public static final class Builder {
        private final Map<String, Integer> ids = new LinkedHashMap<>();
        private final List<String> versions = new ArrayList<>();
        private final List<String> names = new ArrayList<>();
        private int[] parent = new int[64];
        private int size;

        private Builder() {}

        /** Registers an alias without linking it to anything. */
        public Builder alias(String version, String name) {
            id(version, name);
            return this;
        }

        /** One rule row: {@code fromName} in {@code fromVersion} is the same class as {@code toName} in {@code toVersion}. */
        public Builder rename(String fromVersion, String fromName, String toVersion, String toName) {
            if (fromName == null || toName == null || fromName.isEmpty() || toName.isEmpty()) return this;
            if (fromVersion.equals(toVersion) && fromName.equals(toName)) return this;
            union(id(fromVersion, fromName), id(toVersion, toName));
            return this;
        }

        private int id(String version, String name) {
            String k = key(version, name);
            Integer existing = ids.get(k);
            if (existing != null) return existing;
            int index = size++;
            ids.put(k, index);
            versions.add(version);
            names.add(name);
            if (index == parent.length) parent = Arrays.copyOf(parent, parent.length * 2);
            parent[index] = index;
            return index;
        }

        private int find(int x) {
            while (parent[x] != x) {
                parent[x] = parent[parent[x]];
                x = parent[x];
            }
            return x;
        }

        private void union(int a, int b) {
            int ra = find(a), rb = find(b);
            if (ra != rb) parent[ra] = rb;
        }

        private static boolean better(String version, String name, String bestVersion, String bestName) {
            int rank = RuleVersions.rank(version), bestRank = RuleVersions.rank(bestVersion);
            if (rank != bestRank) return rank > bestRank;
            return preferredName(name, bestName);
        }

        /** Within one version: a packaged name over a bare notch name, then lexicographic. */
        private static boolean preferredName(String name, String other) {
            boolean packaged = name.indexOf('/') >= 0, otherPackaged = other.indexOf('/') >= 0;
            if (packaged != otherPackaged) return packaged;
            return name.compareTo(other) < 0;
        }

        public SingleClassRule build() {
            // 1. components of the rename rows
            Map<Integer, List<Integer>> components = new LinkedHashMap<>();
            for (int i = 0; i < size; i++) components.computeIfAbsent(find(i), k -> new ArrayList<>()).add(i);

            // 2. each component's provisional canonical name (its newest alias's name) ...
            // Same name in the same era is the same class; a legacy name and a modern name that happen to coincide
            // (1.12.2's BlockState and 1.13.2's) stay apart: the eras name their classes differently.
            Map<String, List<Integer>> byName = new LinkedHashMap<>();
            for (List<Integer> component : components.values()) {
                int newest = newest(component);
                boolean modern = false;
                for (int alias : component) {
                    if (RuleVersions.isModernEra(versions.get(alias))) {
                        modern = true;
                        break;
                    }
                }
                String name = names.get(newest);
                byName.computeIfAbsent((modern ? "modern\t" : "legacy\t") + name, k -> new ArrayList<>()).addAll(component);
            }

            // 3. ... and components that pick the same canonical name are one class (a gap in the rename tables)
            Map<String, String> canonicalByAlias = new LinkedHashMap<>();
            Map<String, Identity> identities = new LinkedHashMap<>();
            for (Map.Entry<String, List<Integer>> entry : byName.entrySet()) {
                String canonical = entry.getKey().substring(entry.getKey().indexOf('\t') + 1);
                List<Integer> aliases = entry.getValue();
                int representative = newest(aliases);
                String anchorVersion = versions.get(representative);
                boolean modernEra = false;
                List<String> aliasList = new ArrayList<>(aliases.size());
                Map<String, String> nameByVersion = new LinkedHashMap<>();
                for (int alias : aliases) {
                    String version = versions.get(alias), name = names.get(alias);
                    canonicalByAlias.put(key(version, name), canonical);
                    if (RuleVersions.isModernEra(version)) modernEra = true;
                    aliasList.add(version + ":" + name);
                    String existing = nameByVersion.get(version);
                    if (existing == null || preferredName(name, existing)) nameByVersion.put(version, name);
                }
                Collections.sort(aliasList);
                identities.put(canonical, new Identity(canonical, anchorVersion, modernEra, aliasList, nameByVersion));
            }
            return new SingleClassRule(Collections.unmodifiableMap(canonicalByAlias), Collections.unmodifiableMap(identities));
        }

        private int newest(List<Integer> aliases) {
            int best = aliases.get(0);
            for (int i = 1; i < aliases.size(); i++) {
                int candidate = aliases.get(i);
                if (better(versions.get(candidate), names.get(candidate), versions.get(best), names.get(best))) best = candidate;
            }
            return best;
        }
    }
}