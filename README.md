# Composite multifields in AEM asset metadata

AEM's metadata schema editor has no field type for **repeating groups**. One photo can show three products, each with its own SKU, colour, size and material, but a *Multi Value Text* field keeps the values and loses which value belongs to which product.

This repo shows how to:

1. put a **composite multifield** into an asset metadata schema, and
2. **fill it automatically from XMP** on upload, as a post-processing step on AEM as a Cloud Service.

Companion code for the article *Repeating groups in AEM asset metadata: the missing field type*.

![Example asset: corner sofa, floor lamp, nesting tables and chevron rug](samples/living-room-0042-preview.png)

*Photo by [Sven Brandsma](https://unsplash.com/@seffen99) on [Unsplash](https://unsplash.com/photos/light-candle-on-round-white-coffee-table-and-sectional-sofa-GZ5cKOgeIB0).*

## The example

A photo studio writes the products shown in each image into XMP under a custom namespace, `shoot` (`http://ns.example.com/shoot/1.0/`), as **parallel ordered arrays**. Position *i* in every array belongs to product *i*:

| XMP array | Composite field | Type |
| --- | --- | --- |
| `shoot:ProductSKU` | `sku` | text |
| `shoot:Collection` | `collection` | tag under `shoot:collection` |
| `shoot:Colour` | `colour` | tag under `shoot:colour` |
| `shoot:Size` | `size` | tag under `shoot:size` |
| `shoot:Material` | `material` | tag under `shoot:material` |

After processing, each product becomes a child node: `jcr:content/metadata/productsShown/item0`, `item1`, and so on.

Text is matched to tags by tag title (case-insensitive), tag name, a `synonyms` property on the tag (`SS27` → *Spring/Summer 2027*), or a slug of the text. Values with no matching tag are left empty and logged. `None` and blank values are skipped.

## What's in here

Files sit at the same paths as in an [AEM Project Archetype](https://github.com/adobe/aem-project-archetype) project, so you can copy them into yours.

| Path | What |
| --- | --- |
| `core/.../ProductsShownMapper.java` | The mapping: XMP arrays → `productsShown/item{n}`, with tag lookup. Doesn't commit. |
| `core/.../ProductsShownProcess.java` | Workflow step *Example: Map products shown*. Keeps existing items unless the process argument is `overwrite=true`. |
| `core/src/test/...` | Unit tests (JUnit 5, AEM Mocks, Mockito). |
| `ui.content/.../metadataschema/products-shown` | Metadata schema form with the composite field. |
| `ui.content/.../workflow/models/example-products-shown` | Workflow model: our step, then *Workflow Completed*. Design-time (`/conf`) and runtime (`/var`) copies. |
| `ui.content/.../_cq_tags/shoot` | Sample tags, including `synonyms`. |
| `ui.config/.../config.author/...CustomDamWorkflowRunnerImpl.cfg.json` | Runs the model after asset processing for `/content/dam/products`. |
| `ui.config/.../config/...RepositoryInitializer~products-shown.cfg.json` | Registers the `shoot` namespace before the first upload. |
| `samples/living-room-0042.tif` (`.xmp`) | Test image with four products in its XMP: sofa, floor lamp, nesting tables, rug. "Anthracite", "SS27" and the sizes resolve through tag synonyms; the lamp's size is `None` and stays empty. |

## Adding it to your project

1. Copy the files into your archetype project. Rename `com.example.aem.metadata`, `example`, `shoot` and `/content/dam/products` to match yours.
2. In `core/pom.xml`, if your project pins import ranges in the bnd instructions, add:
   ```
   com.adobe.granite.workflow;version=0.0.0,\
   com.adobe.granite.workflow.exec;version=0.0.0,\
   com.adobe.granite.workflow.metadata;version=0.0.0,\
   ```
3. Add the roots from `ui.content/src/main/content/META-INF/vault/filter.xml` to your `ui.content` filter.
4. If your `ui.content` uses the FileVault `jackrabbit-filter` validator with `validRoots`, add `/var/workflow/models`.
5. Build, deploy, and upload `samples/living-room-0042.tif` to `/content/dam/products/...`. Assign the *Products shown* schema to that folder to see the field.

**Existing assets:** start `example-products-shown` on the folder once. With `overwrite=true` on the step it rebuilds everything; without it, it only fills assets that don't have `productsShown` yet.

## Know the limits

- **Schema editor:** it shows the composite as plain *Multi Value Text*. Saving the form there can flatten it. Deploy the schema; don't edit it in the UI.
- **Assets view and Content Hub** use their own metadata forms and don't show the field.
- **Bulk metadata editing** and composites don't work well together.
- **Search facets** expect flat properties, not child nodes. If you need facets, also keep flat copies of the values.
- **Local SDK:** post-processing runs only at the end of the SDK's *Asset Processing on SDK* workflow. If an earlier step fails (for example Dynamic Media upload), your step never runs. Start the model by hand to test.
- **The config PID is `CustomDamWorkflowRunnerImpl`**, not `…DAM…`.

## Licence

Code: MIT. See [LICENSE](LICENSE).

Sample photo: by Sven Brandsma, used under the [Unsplash License](https://unsplash.com/license).
