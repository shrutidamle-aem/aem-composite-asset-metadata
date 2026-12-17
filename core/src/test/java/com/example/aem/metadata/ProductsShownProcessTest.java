package com.example.aem.metadata;

import com.adobe.granite.workflow.WorkflowSession;
import com.adobe.granite.workflow.exec.WorkItem;
import com.adobe.granite.workflow.exec.WorkflowData;
import com.adobe.granite.workflow.metadata.MetaDataMap;
import io.wcm.testing.mock.aem.junit5.AemContext;
import io.wcm.testing.mock.aem.junit5.AemContextExtension;
import org.apache.sling.api.resource.Resource;
import org.apache.sling.api.resource.ResourceResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(AemContextExtension.class)
class ProductsShownProcessTest {

    private static final String ASSET = "/content/dam/products/2027/living-room-0042.tif";
    private static final String METADATA = ASSET + "/jcr:content/metadata";

    private final AemContext context = new AemContext();
    private final ProductsShownProcess process = new ProductsShownProcess();

    @BeforeEach
    void setUp() {
        context.create().resource("/content/cq:tags/shoot", "jcr:primaryType", "cq:Tag");
        context.create().resource("/content/cq:tags/shoot/colour", "jcr:primaryType", "cq:Tag");
        context.create().resource("/content/cq:tags/shoot/colour/sage",
            "jcr:primaryType", "cq:Tag", "jcr:title", "Sage");
        context.create().resource(ASSET, "jcr:primaryType", "dam:Asset");
        context.create().resource(ASSET + "/jcr:content", "jcr:primaryType", "nt:unstructured");
        context.create().resource(ASSET + "/jcr:content/renditions/original", "jcr:primaryType", "nt:file");
        context.create().resource(METADATA,
            "shoot:ProductSKU", new String[] {"SOF-1042"},
            "shoot:Colour", new String[] {"Sage"});
    }

    @Test
    void writesItemsForTheAssetPayload() throws Exception {
        process.execute(workItem(ASSET), session(), args(""));

        Resource item = context.resourceResolver().getResource(METADATA + "/productsShown/item0");
        assertNotNull(item);
        assertEquals("SOF-1042", item.getValueMap().get("sku", String.class));
        assertEquals("shoot:colour/sage", item.getValueMap().get("colour", String.class));
    }

    @Test
    void renditionPayloadResolvesToItsAsset() throws Exception {
        process.execute(workItem(ASSET + "/jcr:content/renditions/original"), session(), args(""));

        assertNotNull(context.resourceResolver().getResource(METADATA + "/productsShown/item0"));
    }

    @Test
    void keepsEditedItemsUnlessOverwriteIsSet() throws Exception {
        context.create().resource(METADATA + "/productsShown/item0", "sku", "edited");

        process.execute(workItem(ASSET), session(), args(""));
        assertEquals("edited", skuOfFirstItem());

        process.execute(workItem(ASSET), session(), args("overwrite=true"));
        assertEquals("SOF-1042", skuOfFirstItem());
    }

    @Test
    void payloadOutsideAnAssetIsIgnored() throws Exception {
        context.create().resource("/content/dam/products/folder", "jcr:primaryType", "sling:Folder");

        process.execute(workItem("/content/dam/products/folder"), session(), args(""));
        process.execute(workItem("/content/dam/products/missing"), session(), args(""));

        assertNull(context.resourceResolver().getResource("/content/dam/products/folder/productsShown"));
    }

    @Test
    void sessionWithoutResolverDoesNothing() throws Exception {
        process.execute(workItem(ASSET), mock(WorkflowSession.class), args(""));

        assertNull(context.resourceResolver().getResource(METADATA + "/productsShown"));
    }

    private String skuOfFirstItem() {
        return context.resourceResolver().getResource(METADATA + "/productsShown/item0")
            .getValueMap().get("sku", String.class);
    }

    private WorkflowSession session() {
        WorkflowSession session = mock(WorkflowSession.class);
        ResourceResolver resolver = context.resourceResolver();
        when(session.adaptTo(ResourceResolver.class)).thenReturn(resolver);
        return session;
    }

    private static WorkItem workItem(String payload) {
        WorkflowData data = mock(WorkflowData.class);
        when(data.getPayload()).thenReturn(payload);
        WorkItem item = mock(WorkItem.class);
        when(item.getWorkflowData()).thenReturn(data);
        return item;
    }

    private static MetaDataMap args(String processArgs) {
        MetaDataMap map = mock(MetaDataMap.class);
        when(map.get(ProductsShownProcess.PROCESS_ARGS, "")).thenReturn(processArgs);
        return map;
    }
}
