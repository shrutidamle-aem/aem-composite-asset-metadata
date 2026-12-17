package com.example.aem.metadata;

import com.day.cq.tagging.Tag;
import com.day.cq.tagging.TagManager;
import org.apache.commons.lang3.StringUtils;
import org.apache.sling.api.resource.PersistenceException;
import org.apache.sling.api.resource.Resource;
import org.apache.sling.api.resource.ResourceResolver;
import org.apache.sling.api.resource.ValueMap;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Turns a repeating group stored in XMP as parallel ordered arrays into the child
 * nodes a composite multifield reads.
 *
 * <p>The studio writes one array per attribute; index {@code i} of every array
 * belongs to product {@code i}:
 * <pre>
 *   shoot:ProductSKU = [SOF-1042, LMP-0311]      productsShown/item0 { sku, colour, ... }
 *   shoot:Colour     = [Sage, Brass]         →   productsShown/item1 { sku, colour, ... }
 * </pre>
 *
 * <p>Text values for tag fields are resolved to tags under the field's tag root, by
 * tag title, tag name or one of the tag's {@value #SYNONYMS_PROPERTY} ("SS27" →
 * "Spring/Summer 2027"), then by a slug of the text. A value with no matching tag is
 * left out and reported in {@link Result#unmatched()}. {@code None} and blank entries
 * are skipped.
 *
 * <p>Does not commit; the caller owns the session.
 */
public final class ProductsShownMapper {

    /** Child node of {@code jcr:content/metadata} that the composite multifield reads. */
    public static final String NODE_NAME = "productsShown";

    /** Multi-value property on a tag listing alternative spellings of its title. */
    public static final String SYNONYMS_PROPERTY = "synonyms";

    static final String ITEM_PREFIX = "item";
    static final String NONE = "None";

    /** XMP array, composite field, tag root ({@code null} = plain text). */
    enum Column {
        SKU("shoot:ProductSKU", "sku", null),
        COLLECTION("shoot:Collection", "collection", "shoot:collection"),
        COLOUR("shoot:Colour", "colour", "shoot:colour"),
        SIZE("shoot:Size", "size", "shoot:size"),
        MATERIAL("shoot:Material", "material", "shoot:material");

        final String xmpProperty;
        final String field;
        final String tagRoot;

        Column(String xmpProperty, String field, String tagRoot) {
            this.xmpProperty = xmpProperty;
            this.field = field;
            this.tagRoot = tagRoot;
        }
    }

    /** What {@link #map} did. */
    public enum Outcome {
        /** The node was (re)written. */
        WRITTEN,
        /** The node already existed and overwrite was off. */
        KEPT_EXISTING,
        /** The asset carries none of the XMP arrays. */
        NO_DATA
    }

    /**
     * @param outcome   what happened
     * @param items     number of items written (0 unless {@link Outcome#WRITTEN})
     * @param unmatched values that had no tag, as {@code "<field> #<n>: <value>"}
     */
    public record Result(Outcome outcome, int items, List<String> unmatched) {
    }

    private ProductsShownMapper() {
    }

    /**
     * Maps the XMP arrays on {@code metadata} to {@code metadata/productsShown}.
     *
     * @param metadata   the asset's {@code jcr:content/metadata} resource
     * @param tagManager resolves text to tag IDs; {@code null} leaves all tag fields empty
     * @param overwrite  rebuild the node even when it already exists
     */
    public static Result map(Resource metadata, TagManager tagManager, boolean overwrite)
        throws PersistenceException {
        Resource existing = metadata.getChild(NODE_NAME);
        if (existing != null && !overwrite) {
            return new Result(Outcome.KEPT_EXISTING, 0, Collections.emptyList());
        }

        ValueMap properties = metadata.getValueMap();
        Map<Column, String[]> columns = new LinkedHashMap<>();
        int count = 0;
        for (Column column : Column.values()) {
            String[] values = properties.get(column.xmpProperty, new String[0]);
            columns.put(column, values);
            count = Math.max(count, values.length);
        }
        if (count == 0) {
            return new Result(Outcome.NO_DATA, 0, Collections.emptyList());
        }

        ResourceResolver resolver = metadata.getResourceResolver();
        if (existing != null) {
            resolver.delete(existing);
        }
        Resource parent = resolver.create(metadata, NODE_NAME,
            Collections.singletonMap("jcr:primaryType", "nt:unstructured"));

        TagLookup tags = new TagLookup(tagManager, resolver);
        List<String> unmatched = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            Map<String, Object> item = new HashMap<>();
            item.put("jcr:primaryType", "nt:unstructured");
            item.putAll(fieldsAt(columns, i, tags, unmatched));
            resolver.create(parent, ITEM_PREFIX + i, item);
        }
        return new Result(Outcome.WRITTEN, count, unmatched);
    }

    private static Map<String, Object> fieldsAt(
        Map<Column, String[]> columns, int index, TagLookup tags, List<String> unmatched) {
        Map<String, Object> fields = new LinkedHashMap<>();
        for (Map.Entry<Column, String[]> entry : columns.entrySet()) {
            Column column = entry.getKey();
            String[] values = entry.getValue();
            String raw = index < values.length ? StringUtils.trimToNull(values[index]) : null;
            if (raw == null || NONE.equalsIgnoreCase(raw)) {
                continue;
            }
            if (column.tagRoot == null) {
                fields.put(column.field, raw);
                continue;
            }
            String tagId = tags.find(column.tagRoot, raw);
            if (tagId != null) {
                fields.put(column.field, tagId);
            } else {
                unmatched.add(column.field + " #" + (index + 1) + ": " + raw);
            }
        }
        return fields;
    }

    /** "Off White" → "off-white". */
    static String slug(String value) {
        return normalise(value).replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "");
    }

    private static String normalise(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    /** Indexes each tag root once per asset: title, name, synonyms and slugged title → tag ID. */
    private static final class TagLookup {

        private final TagManager tagManager;
        private final ResourceResolver resolver;
        private final Map<String, Map<String, String>> byRoot = new HashMap<>();

        TagLookup(TagManager tagManager, ResourceResolver resolver) {
            this.tagManager = tagManager;
            this.resolver = resolver;
        }

        String find(String root, String value) {
            if (tagManager == null) {
                return null;
            }
            Map<String, String> index = byRoot.computeIfAbsent(root, this::index);
            String hit = index.get(normalise(value));
            return hit != null ? hit : index.get(slug(value));
        }

        private Map<String, String> index(String root) {
            Map<String, String> index = new HashMap<>();
            Tag rootTag = tagManager.resolve(root);
            if (rootTag == null) {
                return index;
            }
            Iterator<Tag> tags = rootTag.listAllSubTags();
            while (tags.hasNext()) {
                Tag tag = tags.next();
                index.putIfAbsent(normalise(tag.getTitle()), tag.getTagID());
                index.putIfAbsent(normalise(tag.getName()), tag.getTagID());
                for (String synonym : synonyms(tag.getPath())) {
                    index.putIfAbsent(normalise(synonym), tag.getTagID());
                }
                index.putIfAbsent(slug(tag.getTitle()), tag.getTagID());
            }
            return index;
        }

        private String[] synonyms(String tagPath) {
            Resource resource = resolver.getResource(tagPath);
            return resource == null ? new String[0]
                : resource.getValueMap().get(SYNONYMS_PROPERTY, new String[0]);
        }
    }
}
