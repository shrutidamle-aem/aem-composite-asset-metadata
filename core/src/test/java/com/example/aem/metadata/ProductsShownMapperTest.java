package com.example.aem.metadata;

import com.day.cq.tagging.TagManager;
import io.wcm.testing.mock.aem.junit5.AemContext;
import io.wcm.testing.mock.aem.junit5.AemContextExtension;
import org.apache.sling.api.resource.PersistenceException;
import org.apache.sling.api.resource.Resource;
import org.apache.sling.api.resource.ValueMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ExtendWith(AemContextExtension.class)
class ProductsShownMapperTest {

    private final AemContext context = new AemContext();

    private int index;

    @BeforeEach
    void setUp() {
        tag("shoot", null);
        tag("shoot/collection", null);
        context.create().resource("/content/cq:tags/shoot/collection/spring-summer-2027",
            "jcr:primaryType", "cq:Tag",
            "jcr:title", "Spring/Summer 2027",
            ProductsShownMapper.SYNONYMS_PROPERTY, new String[] {"SS27"});
        tag("shoot/collection/core", "Core");
        tag("shoot/colour", null);
        tag("shoot/colour/sage", "Sage");
        tag("shoot/colour/brass", "Brass");
        tag("shoot/colour/off-white", null);
        tag("shoot/size", null);
        tag("shoot/size/large", "Large");
        tag("shoot/material", null);
        tag("shoot/material/linen", "Linen");
    }

    @Test
    void mapsEveryProductInOrder() throws PersistenceException {
        Resource metadata = metadata(
            "shoot:ProductSKU", new String[] {"SOF-1042", "LMP-0311"},
            "shoot:Collection", new String[] {"SS27", "Core"},
            "shoot:Colour", new String[] {"Sage", "Brass"},
            "shoot:Size", new String[] {"Large", "None"},
            "shoot:Material", new String[] {"Linen", ""});

        ProductsShownMapper.Result result = map(metadata, false);

        assertEquals(ProductsShownMapper.Outcome.WRITTEN, result.outcome());
        assertEquals(2, result.items());
        assertTrue(result.unmatched().isEmpty());
        ValueMap first = item(metadata, 0);
        assertEquals("SOF-1042", first.get("sku", String.class));
        assertEquals("shoot:collection/spring-summer-2027", first.get("collection", String.class));
        assertEquals("shoot:colour/sage", first.get("colour", String.class));
        assertEquals("shoot:size/large", first.get("size", String.class));
        assertEquals("shoot:material/linen", first.get("material", String.class));
        ValueMap second = item(metadata, 1);
        assertEquals("LMP-0311", second.get("sku", String.class));
        assertEquals("shoot:collection/core", second.get("collection", String.class));
        assertFalse(second.containsKey("size"));
        assertFalse(second.containsKey("material"));
    }

    @Test
    void matchesTitleIgnoringCaseNameAndSlug() throws PersistenceException {
        Resource metadata = metadata("shoot:Colour", new String[] {"sage", "off-white", "Off White"});

        map(metadata, false);

        assertEquals("shoot:colour/sage", item(metadata, 0).get("colour", String.class));
        assertEquals("shoot:colour/off-white", item(metadata, 1).get("colour", String.class));
        assertEquals("shoot:colour/off-white", item(metadata, 2).get("colour", String.class));
    }

    @Test
    void valueWithoutTagIsReportedAndLeftOut() throws PersistenceException {
        Resource metadata = metadata(
            "shoot:ProductSKU", new String[] {"RUG-2207"},
            "shoot:Colour", new String[] {"Terracotta"});

        ProductsShownMapper.Result result = map(metadata, false);

        assertEquals(List.of("colour #1: Terracotta"), result.unmatched());
        assertFalse(item(metadata, 0).containsKey("colour"));
        assertEquals("RUG-2207", item(metadata, 0).get("sku", String.class));
    }

    @Test
    void shorterArraysLeaveLaterItemsWithoutThatField() throws PersistenceException {
        Resource metadata = metadata(
            "shoot:ProductSKU", new String[] {"A-1", "B-2", "C-3"},
            "shoot:Colour", new String[] {"Sage"});

        assertEquals(3, map(metadata, false).items());
        assertFalse(item(metadata, 2).containsKey("colour"));
        assertEquals("C-3", item(metadata, 2).get("sku", String.class));
    }

    @Test
    void existingItemsAreKeptWithoutOverwrite() throws PersistenceException {
        Resource metadata = metadata("shoot:ProductSKU", new String[] {"SOF-1042"});
        context.create().resource(metadata.getPath() + "/productsShown/item0", "sku", "edited");

        ProductsShownMapper.Result result = map(metadata, false);

        assertEquals(ProductsShownMapper.Outcome.KEPT_EXISTING, result.outcome());
        assertEquals("edited", item(metadata, 0).get("sku", String.class));
    }

    @Test
    void overwriteRebuildsExistingItems() throws PersistenceException {
        Resource metadata = metadata("shoot:ProductSKU", new String[] {"SOF-1042"});
        context.create().resource(metadata.getPath() + "/productsShown/item0", "sku", "edited");
        context.create().resource(metadata.getPath() + "/productsShown/item1", "sku", "stale");

        ProductsShownMapper.Result result = map(metadata, true);

        assertEquals(ProductsShownMapper.Outcome.WRITTEN, result.outcome());
        assertEquals("SOF-1042", item(metadata, 0).get("sku", String.class));
        assertNull(metadata.getChild("productsShown/item1"));
    }

    @Test
    void assetWithoutXmpArraysGetsNoNode() throws PersistenceException {
        Resource metadata = metadata("dc:title", "Packshot without products");

        assertEquals(ProductsShownMapper.Outcome.NO_DATA, map(metadata, false).outcome());
        assertNull(metadata.getChild(ProductsShownMapper.NODE_NAME));
    }

    @Test
    void withoutTagManagerOnlyTextFieldsAreWritten() throws PersistenceException {
        Resource metadata = metadata(
            "shoot:ProductSKU", new String[] {"SOF-1042"},
            "shoot:Colour", new String[] {"Sage"});

        ProductsShownMapper.Result result = ProductsShownMapper.map(metadata, null, false);

        assertEquals(List.of("colour #1: Sage"), result.unmatched());
        assertEquals("SOF-1042", item(metadata, 0).get("sku", String.class));
    }

    @Test
    void slugTurnsTextIntoATagName() {
        assertEquals("off-white", ProductsShownMapper.slug(" Off White "));
        assertEquals("spring-summer-2027", ProductsShownMapper.slug("Spring/Summer 2027"));
    }

    private ProductsShownMapper.Result map(Resource metadata, boolean overwrite) throws PersistenceException {
        TagManager tagManager = context.resourceResolver().adaptTo(TagManager.class);
        assertNotNull(tagManager);
        return ProductsShownMapper.map(metadata, tagManager, overwrite);
    }

    private Resource metadata(Object... properties) {
        index += 1;
        String asset = "/content/dam/products/test/asset" + index + ".tif";
        context.create().resource(asset, "jcr:primaryType", "dam:Asset");
        context.create().resource(asset + "/jcr:content", "jcr:primaryType", "nt:unstructured");
        return context.create().resource(asset + "/jcr:content/metadata", properties);
    }

    private static ValueMap item(Resource metadata, int i) {
        Resource item = metadata.getChild("productsShown/item" + i);
        assertNotNull(item, "productsShown/item" + i);
        return item.getValueMap();
    }

    private void tag(String path, String title) {
        if (title == null) {
            context.create().resource("/content/cq:tags/" + path, "jcr:primaryType", "cq:Tag");
        } else {
            context.create().resource("/content/cq:tags/" + path,
                "jcr:primaryType", "cq:Tag",
                "jcr:title", title);
        }
    }
}
