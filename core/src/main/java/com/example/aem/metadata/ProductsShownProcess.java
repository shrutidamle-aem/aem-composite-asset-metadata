package com.example.aem.metadata;

import com.adobe.granite.workflow.WorkflowException;
import com.adobe.granite.workflow.WorkflowSession;
import com.adobe.granite.workflow.exec.WorkItem;
import com.adobe.granite.workflow.exec.WorkflowProcess;
import com.adobe.granite.workflow.metadata.MetaDataMap;
import com.day.cq.commons.jcr.JcrConstants;
import com.day.cq.dam.api.DamConstants;
import com.day.cq.tagging.TagManager;
import org.apache.commons.lang3.StringUtils;
import org.apache.sling.api.resource.PersistenceException;
import org.apache.sling.api.resource.Resource;
import org.apache.sling.api.resource.ResourceResolver;
import org.osgi.service.component.annotations.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Post-processing step: fills the composite "Products shown" field from the asset's
 * XMP arrays (see {@link ProductsShownMapper}).
 *
 * <p>Runs in the {@code example-products-shown} workflow model, which the AEMaaCS Custom
 * Workflow Runner starts after asset processing (config {@code CustomDamWorkflowRunnerImpl}).
 *
 * <p>Process argument {@code overwrite=true} rebuilds the node even when it exists. Leave it
 * off in the post-processing model so reprocessing never replaces what an editor changed;
 * use it for a one-off backfill.
 */
@Component(
    service = WorkflowProcess.class,
    property = ProductsShownProcess.PROCESS_LABEL_PROPERTY + "=" + ProductsShownProcess.PROCESS_LABEL)
public class ProductsShownProcess implements WorkflowProcess {

    static final String PROCESS_LABEL_PROPERTY = "process.label";
    static final String PROCESS_LABEL = "Example: Map products shown";
    static final String PROCESS_ARGS = "PROCESS_ARGS";
    static final String ARG_OVERWRITE = "overwrite=true";

    private static final Logger LOG = LoggerFactory.getLogger(ProductsShownProcess.class);

    @Override
    public void execute(WorkItem item, WorkflowSession session, MetaDataMap args) throws WorkflowException {
        ResourceResolver resolver = session.adaptTo(ResourceResolver.class);
        Object payload = item.getWorkflowData().getPayload();
        if (resolver == null || payload == null) {
            return;
        }
        Resource asset = toAsset(resolver.getResource(payload.toString()));
        Resource metadata = asset == null ? null
            : asset.getChild(JcrConstants.JCR_CONTENT + "/" + DamConstants.METADATA_FOLDER);
        if (metadata == null) {
            LOG.debug("Payload {} has no asset metadata; skipped", payload);
            return;
        }
        boolean overwrite = StringUtils.contains(args.get(PROCESS_ARGS, ""), ARG_OVERWRITE);
        try {
            ProductsShownMapper.Result result =
                ProductsShownMapper.map(metadata, resolver.adaptTo(TagManager.class), overwrite);
            if (result.outcome() != ProductsShownMapper.Outcome.WRITTEN) {
                LOG.debug("{}: {}", asset.getPath(), result.outcome());
                return;
            }
            resolver.commit();
            LOG.info("{}: wrote {} products", asset.getPath(), result.items());
            if (!result.unmatched().isEmpty()) {
                LOG.warn("{}: no tag for {}", asset.getPath(), result.unmatched());
            }
        } catch (PersistenceException e) {
            resolver.revert();
            throw new WorkflowException("Could not write products shown for " + asset.getPath(), e);
        }
    }

    /** The payload is the asset or a path inside it (e.g. the original rendition). */
    static Resource toAsset(Resource resource) {
        Resource current = resource;
        while (current != null
            && !DamConstants.NT_DAM_ASSET.equals(current.getValueMap().get(JcrConstants.JCR_PRIMARYTYPE, String.class))) {
            current = current.getParent();
        }
        return current;
    }
}
