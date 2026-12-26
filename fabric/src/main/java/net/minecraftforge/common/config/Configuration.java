package net.minecraftforge.common.config;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Forge 1.12.2 {@code Configuration} shim: a {@code .cfg} file backed by {@code category.key=value} lines
 * (the same layout real Forge 1.12.2 writes, comments above each entry). Mods call it in
 * {@code preInit} to read and store their options; the values are kept in memory and written back on
 * {@link #save()}.
 */
public class Configuration {
    private final File file;
    private final Map<String, String> values = new LinkedHashMap<>();
    private final Map<String, String> comments = new LinkedHashMap<>();
    private final Map<String, String> categoryComments = new LinkedHashMap<>();
    private boolean changed;

    public Configuration(File file) {
        this.file = file;
    }

    public File getConfigFile() {
        return file;
    }

    /** Reads the cfg file when it exists (missing file: defaults only). */
    public void load() {
        if (file == null || !file.isFile()) return;
        try (BufferedReader reader = Files.newBufferedReader(file.toPath(), StandardCharsets.UTF_8)) {
            String pendingComment = null;
            for (String line; (line = reader.readLine()) != null;) {
                String trimmed = line.trim();
                if (trimmed.isEmpty()) {
                    pendingComment = null;
                    continue;
                }
                if (trimmed.startsWith("#")) {
                    String text = trimmed.substring(1).trim();
                    pendingComment = pendingComment == null ? text : pendingComment + "\n" + text;
                    continue;
                }
                int eq = trimmed.indexOf('=');
                if (eq <= 0) continue;
                String key = trimmed.substring(0, eq).trim();
                values.put(key, trimmed.substring(eq + 1).trim());
                if (pendingComment != null) comments.put(key, pendingComment);
                pendingComment = null;
            }
        } catch (IOException e) {
            throw new RuntimeException("Could not load config " + file, e);
        }
    }

    /** Writes every entry back to the cfg file, grouped by category. */
    public void save() {
        if (file == null) return;
        try {
            File parent = file.getParentFile();
            if (parent != null) parent.mkdirs();
            Map<String, List<String>> byCategory = new TreeMap<>();
            for (String key : values.keySet()) {
                int dot = key.indexOf('.');
                String category = dot < 0 ? "" : key.substring(0, dot);
                byCategory.computeIfAbsent(category, k -> new ArrayList<>()).add(key);
            }
            try (BufferedWriter writer = Files.newBufferedWriter(file.toPath(), StandardCharsets.UTF_8)) {
                for (Map.Entry<String, List<String>> group : byCategory.entrySet()) {
                    writer.write("# " + group.getKey());
                    String categoryComment = categoryComments.get(group.getKey());
                    if (categoryComment != null) writer.write(": " + categoryComment.replace("\n", " "));
                    writer.newLine();
                    for (String key : group.getValue()) {
                        String comment = comments.get(key);
                        if (comment != null) {
                            for (String part : comment.split("\n")) writer.write("# " + part);
                            writer.newLine();
                        }
                        writer.write(key + "=" + values.get(key));
                        writer.newLine();
                    }
                    writer.newLine();
                }
            }
            changed = false;
        } catch (IOException e) {
            throw new RuntimeException("Could not save config " + file, e);
        }
    }

    public boolean hasChanged() {
        return changed;
    }

    public boolean hasKey(String category, String key) {
        return values.containsKey(id(category, key));
    }

    /** Forge 1.12.2 {@code hasCategory}: true once any entry (or a comment) exists for the category. */
    public boolean hasCategory(String category) {
        String prefix = (category == null || category.isEmpty() ? "general" : category) + ".";
        for (String key : values.keySet()) {
            if (key.startsWith(prefix)) return true;
        }
        return categoryComments.containsKey(category == null ? "" : category);
    }

    public boolean hasKey(String category, String key, boolean useTree) {
        return hasKey(category, key);
    }

    /** Forge 1.12.2 {@code addCustomCategoryComment}: the comment written above the category on save. */
    public void addCustomCategoryComment(String category, String comment) {
        categoryComments.put(category == null ? "" : category, comment == null ? "" : comment);
        changed = true;
    }

    public Property get(String category, String key, String defaultValue, String comment) {
        return property(category, key, defaultValue, comment);
    }

    public Property get(String category, String key, String defaultValue, String comment, Property.Type type) {
        return property(category, key, defaultValue, comment);
    }

    public int getInt(String category, String key, int defaultValue, String comment) {
        return getInt(category, key, defaultValue, Integer.MIN_VALUE, Integer.MAX_VALUE, comment);
    }

    public int getInt(String category, String key, int defaultValue, int minValue, int maxValue, String comment) {
        Property property = property(category, key, Integer.toString(defaultValue), comment);
        int value;
        try {
            value = Integer.parseInt(property.getString().trim());
        } catch (NumberFormatException e) {
            value = defaultValue;
        }
        if (value < minValue) value = minValue;
        if (value > maxValue) value = maxValue;
        property.setValue(value);
        return value;
    }

    public boolean getBoolean(String category, String key, boolean defaultValue, String comment) {
        Property property = property(category, key, Boolean.toString(defaultValue), comment);
        String text = property.getString().trim();
        boolean value = text.equalsIgnoreCase("true") || text.equalsIgnoreCase("false") ? Boolean.parseBoolean(text) : defaultValue;
        property.setValue(value);
        return value;
    }

    public float getFloat(String category, String key, float defaultValue, String comment) {
        Property property = property(category, key, Float.toString(defaultValue), comment);
        float value;
        try {
            value = Float.parseFloat(property.getString().trim());
        } catch (NumberFormatException e) {
            value = defaultValue;
        }
        property.setValue(value);
        return value;
    }

    public float getFloat(String category, String key, float defaultValue, float minValue, float maxValue, String comment) {
        Property property = property(category, key, Float.toString(defaultValue), comment);
        float value;
        try {
            value = Float.parseFloat(property.getString().trim());
        } catch (NumberFormatException e) {
            value = defaultValue;
        }
        if (value < minValue) value = minValue;
        if (value > maxValue) value = maxValue;
        property.setValue(value);
        return value;
    }

    public double getDouble(String category, String key, double defaultValue, String comment) {
        Property property = property(category, key, Double.toString(defaultValue), comment);
        double value;
        try {
            value = Double.parseDouble(property.getString().trim());
        } catch (NumberFormatException e) {
            value = defaultValue;
        }
        property.setValue(value);
        return value;
    }

    public String getString(String category, String key, String defaultValue, String comment) {
        Property property = property(category, key, defaultValue == null ? "" : defaultValue, comment);
        return property.getString();
    }

    public String[] getStringList(String category, String key, String[] defaultValue, String comment) {
        Property property = property(category, key, String.join(",", defaultValue == null ? new String[0] : defaultValue), comment);
        String text = property.getString().trim();
        return text.isEmpty() ? new String[0] : text.split("\\s*,\\s*");
    }

    public String[] getStringList(String category, String key, String[] defaultValue, String comment, String[] validValues) {
        return getStringList(category, key, defaultValue, comment);
    }

    /** The category view (Forge 1.12.2 {@code config.getCategory(name).get(key)}). */
    public Category getCategory(String name) {
        return new Category(this, name);
    }

    Property property(String category, String key, String defaultValue, String comment) {
        String id = id(category, key);
        if (!values.containsKey(id)) {
            values.put(id, defaultValue);
            changed = true;
        }
        if (comment != null && !comments.containsKey(id)) comments.put(id, comment);
        return new Property(this, id);
    }

    String raw(String id) {
        return values.get(id);
    }

    void rawSet(String id, String value) {
        if (!Objects.equals(values.get(id), value)) {
            values.put(id, value);
            changed = true;
        }
    }

    private static String id(String category, String key) {
        return (category == null || category.isEmpty() ? "general" : category) + "." + key;
    }

    /** One configuration value, Forge 1.12.2 {@code Property} shape. */
    public static class Property {
        public enum Type { STRING, INTEGER, BOOLEAN, DOUBLE }

        private final Configuration config;
        private final String id;

        Property(Configuration config, String id) {
            this.config = config;
            this.id = id;
        }

        public String getName() {
            int dot = id.indexOf('.');
            return dot < 0 ? id : id.substring(dot + 1);
        }

        public String getString() {
            String value = config.raw(id);
            return value == null ? "" : value;
        }

        public int getInt() {
            try {
                return Integer.parseInt(getString().trim());
            } catch (NumberFormatException e) {
                return 0;
            }
        }

        public int getInt(int defaultValue) {
            try {
                return Integer.parseInt(getString().trim());
            } catch (NumberFormatException e) {
                return defaultValue;
            }
        }

        public boolean getBoolean() {
            return Boolean.parseBoolean(getString().trim());
        }

        public boolean getBoolean(boolean defaultValue) {
            String text = getString().trim();
            return text.equalsIgnoreCase("true") || text.equalsIgnoreCase("false") ? Boolean.parseBoolean(text) : defaultValue;
        }

        public float getFloat() {
            try {
                return Float.parseFloat(getString().trim());
            } catch (NumberFormatException e) {
                return 0f;
            }
        }

        public double getDouble() {
            try {
                return Double.parseDouble(getString().trim());
            } catch (NumberFormatException e) {
                return 0d;
            }
        }

        public void setValue(String value) {
            config.rawSet(id, value == null ? "" : value);
        }

        public void setValue(int value) {
            setValue(Integer.toString(value));
        }

        public void setValue(boolean value) {
            setValue(Boolean.toString(value));
        }

        public void setValue(float value) {
            setValue(Float.toString(value));
        }

        public void setValue(double value) {
            setValue(Double.toString(value));
        }

        public void setComment(String comment) {
            // comments are attached when the property is first created; nothing to write back here
        }

        public boolean wasRead() {
            return config.raw(id) != null;
        }
    }

    /** The properties of one category (Forge 1.12.2 {@code Configuration.Category}). */
    public static class Category {
        private final Configuration config;
        private final String name;

        Category(Configuration config, String name) {
            this.config = config;
            this.name = name == null ? "" : name;
        }

        public String getName() {
            return name;
        }

        public boolean containsKey(String key) {
            return config.hasKey(name, key);
        }

        public Property get(String key) {
            return config.property(name, key, "", null);
        }

        public void setComment(String comment) {
            config.addCustomCategoryComment(name, comment);
        }

        public void put(String key, Object value) {
            config.property(name, key, String.valueOf(value), null).setValue(String.valueOf(value));
        }
    }
}