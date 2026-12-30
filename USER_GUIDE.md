# User Guide

## Table of contents

* [Export panel layout](#export-panel-layout)
* [Style packages](#style-packages)
* [Options](#options)
    * [Cover page](#cover-page)
    * [CSS](#css)
    * [Header and footer](#header-and-footer)
    * [Localization](#localization)
    * [Webhooks](#webhooks)
    * [Headings color](#headings-color)
    * [Paper size](#paper-size)
    * [Orientation](#orientation)
        * [Paper size of a page break](#paper-size-of-a-page-break)
    * [PDF variant](#pdf-variant)
    * [Embed full fonts (no subsetting)](#embed-full-fonts-no-subsetting)
    * [Fit images and tables to page width](#fit-images-and-tables-to-page-width)
    * [Follow HTML presentational hints](#follow-html-presentational-hints)
    * [Comments rendering](#comments-rendering)
    * [Watermark](#watermark)
    * [Cut empty chapters](#cut-empty-chapters)
    * [Cut empty Workitem attributes](#cut-empty-workitem-attributes)
    * [Cut local Polarion URLs](#cut-local-polarion-urls)
    * [Mark referenced Workitems](#mark-referenced-workitems)
    * [Specific higher level chapters](#specific-higher-level-chapters)
    * [Custom styles of numbered lists](#custom-styles-of-numbered-lists)
    * [Localize enums](#localize-enums)
    * [Specific Workitem roles](#specific-workitem-roles)
    * [Work items query](#work-items-query)
    * [Metadata fields](#metadata-fields)
    * [Document language custom field (hyphenation)](#document-language-custom-field-hyphenation)
    * [File name](#file-name)
    * [Test Run attachments](#test-run-attachments)
        * [Download attachments](#download-attachments)
        * [Embed attachments into resulted PDF](#embed-attachments-into-resulted-pdf)
* [Page breaks on Live Report page](#page-breaks-on-live-report-page)
* [No Page Break of a work item](#no-page-break-of-a-work-item)
* [Bulk PDF Export](#bulk-pdf-export)
* [Export one widget of a Live Report](#export-one-widget-of-a-live-report)
    * [For widget developers](#for-widget-developers)

## Export panel layout
As the extension is installed and configured to appear on Document Properties pane, you can open any document in a project where you configured PDF exporter, open Document Properties sidebar and you will see following section added there:

![Side panel](docs/user_guide/img/side_panel.png)

If you use bulk export or button from the toolbar, Live Report or Test Run pages then modal popup appears with the same options but slightly different layout:

![Popup content](docs/user_guide/img/popup.png)

## Style packages
All exporter settings are combined into named style packages. Different packages can be configured in different ways and can also hide their settings from being redefined by the end user. In such cases you will be able only to select a package to use without the possibility to redefine its settings:

![Style packages](docs/user_guide/img/style_packages.png)

The dropdown offers the packages of the project you export from and the packages defined for the whole
Polarion. A project can be configured to offer its own packages only, in which case the ones of the global
level do not appear there. Ask your project administrator which packages your project offers.

## Options
A package can also expose its options to be redefined by the end user before exporting a document into PDF.

### Cover page
In the first line of options pane there is a checkbox "Cover page". If ticked, a dropdown will appear on the right-hand side to select the predefined cover page template to use during PDF generation:

![Cover page](docs/user_guide/img/cover_page.png)

### CSS
There can be different CSS settings created on admin pane each having its own name. You can choose which of them to use during PDF generation in the second dropdown of options pane:

![CSS](docs/user_guide/img/css.png)

An image a CSS rule names, `background: url(...)` for example, is embedded into the PDF by the extension.
The address goes through the resource policy of the server, so it is not always embedded: a host the policy
does not allow, a resource which needs a login and a response which is not an image are all refused. The
rest of the CSS still applies, the image becomes a transparent placeholder, and the message at the end of
the export names every address which was not embedded. The Polarion log names the reason for each.

### Header and footer
Settings for header/footer of generated PDF document are also grouped into named settings and can be chosen in next dropdown:

![Header/Footer](docs/user_guide/img/header_footer.png)

Tick "First page header/footer" below it to give the first page a header and footer of its own, chosen in the dropdown next to it.
The other pages keep the header and footer above. See [Configuration](CONFIGURATION.md#different-header-and-footer-on-the-first-page).

### Localization
The same relates to localization settings. The one to use during PDF generation can be selected in the next dropdown:

![Localization](docs/user_guide/img/localization.png)

### Webhooks
In this section, you can choose a specific webhook for custom HTML processing before sending it to WeasyPrint:

![Webhooks](docs/user_guide/img/webhooks.png)

A webhook can be configured to stop the export if it fails, for example when it validates the document and finds a problem.
The export then shows the message of the webhook. See [Failing the export on a webhook error](CONFIGURATION.md#failing-the-export-on-a-webhook-error).

### Headings color
By default, dark blue color (Polarion's default) is used for headings, but you can change this by selecting any other color:

![Headings color](docs/user_guide/img/headers_color.png)

As a result, the headings of the generated PDF will be of selected color:

![Headings color result](docs/user_guide/img/headers_color_result.png)

### Paper size
This option specifies the paper size of the generated PDF document. Default is "A4".

### Orientation
This option serves as a document-wide page orientation setting, either "Portrait" (default) or "Landscape". If you don't have page breaks in a document, then all pages in generated PDF file will have an orientation selected by you in this dropdown. However you can insert a page break in document and override this document-wide setting for certain pages (starting from page break and above till the beginning of document or till other page break). Page breaks can be inserted via the toolbar button:

![Orientation](docs/user_guide/img/orientation.png)

And then you can specify custom orientation for this page break:

![Orientation page break](docs/user_guide/img/orientation_page_break.png)

#### Paper size of a page break
A page break can also give the pages above it a paper size of their own, for example A3 for a section with a wide table.
Next to **Orientation**, the context menu of a page break has a **Paper Size** submenu that lists the paper sizes of
the export. **Default** prints the section on the paper size selected for the whole document. The paper size applies to
the same pages as the orientation of the page break: those from the previous page break, or from the beginning of the
document, down to this page break. It does not carry over to the pages below it.

The extension adds the menu item by itself, no configuration is needed. Polarion itself does not know about the paper
size, so:
* the paper size is stored in the page break, so it is saved with the document and kept when the page break is copied.
  When the extension is removed, the next save of the document drops it;
* a style package with custom CSS that defines its own named pages (`@page portA4`, `@page landA4`, ...) also needs
  the pages of the paper sizes its page breaks use, for example `@page landA3` and `.landA3 {page: landA3}`.

### PDF variant

This configuration property allows selecting a PDF variant to be used for PDF generation. The following variants are supported:

| Variant      | Description                                                      | Notes |
|--------------|------------------------------------------------------------------|-------|
| **pdf/a-1a** | Accessible PDF/A-1 (tagged, Unicode)                             | Icon fonts issue* |
| **pdf/a-1b** | Basic visual preservation (older PDF standard)                   | |
| **pdf/a-2a** | Accessible PDF/A-2 (tagged, Unicode, modern features)            | Icon fonts issue* |
| **pdf/a-2b** | Basic visual preservation with modern features like transparency | Default |
| **pdf/a-2u** | Visual preservation + searchable text (Unicode)                  | |
| **pdf/a-3a** | Accessible PDF/A-3 (tagged, Unicode, file attachments)           | Icon fonts issue* |
| **pdf/a-3b** | Visual preservation with file attachments                        | |
| **pdf/a-3u** | Visual preservation + searchable text with file attachments      | |
| **pdf/a-4e** | PDF/A-4 for engineering documents (allows 3D, RichMedia)         | |
| **pdf/a-4f** | PDF/A-4 with embedded files                                      | Requires attachments |
| **pdf/a-4u** | Searchable text + PDF 2.0 features                               | |
| **pdf/ua-1** | Accessible PDF for assistive technologies (ISO 14289-1)          | Recommended for accessibility |
| **pdf/ua-2** | Accessible PDF for assistive technologies (ISO 14289-2:2024)     | Partial support, see below |

The default value is `pdf/a-2b`.

**Important notes:**

- **\*Icon fonts issue:** PDF/A "A" (accessible) variants (`pdf/a-1a`, `pdf/a-2a`, `pdf/a-3a`) require ActualText for Unicode Private Use Area (PUA) characters. Icon fonts like FontAwesome (used by Polarion) use PUA codepoints, causing validation failures. Use "B" or "U" variants instead if your documents contain icons.

- **Sticky notes (native PDF annotations) are not compatible with PDF/A.** If you need PDF/A-compliant documents with comments, use inline comment rendering instead of "as sticky notes" option.

- **pdf/a-4f** requires documents to have attachments (embedded files) per ISO 19005-4:2020. Only an export of a Test Run embeds any, through the "Embed attachments into resulted PDF" option, so this variant fits a Test Run which has attachments.

- **pdf/ua-2** has incomplete support in WeasyPrint 67.0. Known issues include:
  - Structure destinations required for internal links
  - PDF 2.0 namespace required for Document element
  - Document-Span structure restriction
  - ListNumbering attribute for lists

  If full PDF/UA compliance is required, use **pdf/ua-1** instead.

### Embed full fonts (no subsetting)

By default the fonts used in a document are subsetted: only the glyphs the document actually needs are embedded into the PDF, which keeps the file small. With this option enabled the fonts are embedded in their entirety instead.

Turn it on when the exported PDF is processed further and its complete character set matters - for example when the file is edited in a layout tool afterwards, or handed over to a print shop. The price is the file size: the whole font is embedded even if the document uses a handful of its characters.

This is not a robustness switch. Subsetting keeps a font whole whenever it cannot be applied, so a font that resists subsetting is exported correctly either way; skipping subsetting, on the contrary, can itself fail on a damaged font. The option is off by default.

### Fit images and tables to page width
This option which is on by default tells PDF Exporter to fit images and tables into resulted page width even if their width in the Polarion document exceeds it. Elements exceeding Polarion document width:

![Fit images and tables before](docs/user_guide/img/fit_images_before.png)

Fitting into PDF document width after export:

![Fit images and tables after](docs/user_guide/img/fit_images_after.png)

### Follow HTML presentational hints
If you select this checkbox, WeasyPrint will follow HTML presentational hints. For example, if an HTML element has a ```width``` attribute specified, it will be taken into account despite the fact that its usage is discouraged in favor of specifying width via element's ```style``` attribute.

### Comments rendering
This option, which is on by default, tells PDF Exporter to include Polarion document's comments in the generated PDF document. Following state of the Polarion document:

![Comments](docs/user_guide/img/comments.png)

Will result in the following PDF:

![Comments result](docs/user_guide/img/comments_result.png)

You can control which comments will be included in the generated PDF document - only 'Open' or 'All' (both 'Open' and 'Resolved'):

![Comments rendering type](docs/user_guide/img/comments_rendering_type.png)

It is possible to include all unreferenced comments (they will be added to the end of the generated PDF document):
![Unreferenced comments](docs/user_guide/img/comments_include_unreferenced.png)

Also there is an option to render comments as native PDF annotations (sticky notes) instead of inlined text:
![Comments as sticky notes](docs/user_guide/img/comments_as_sticky_notes.png)

In this case, comments will be accessed as native PDF viewer's sticky notes/bubbles (appearance may vary on different PDF viewers):
![Comments in PDF viewer](docs/user_guide/img/comments_pdf_viewer.png)

> ⚠️ **PDF/A Compatibility Warning:** Native PDF annotations (sticky notes) are **not compatible with PDF/A standards**. When exporting with the "as sticky notes" option enabled, the resulting PDF will fail PDF/A validation (e.g., veraPDF reports errors 6.2.10-2, 6.1.3-1, 6.2.4.3-2, 6.3.2-1, 6.6.2.1-1 for PDF/A-2b). This is because PDF/A requires all annotations to have complete appearance streams, which WeasyPrint-generated sticky notes do not provide. If you need PDF/A-compliant documents with comments, use the default inline rendering (without "as sticky notes" option).

### Watermark
If you select this checkbox, all pages of the resulting PDF document will include a "Confidential" watermark:

![Watermark](docs/user_guide/img/watermark.png)

Text and its styling can be overridden in the administration pane of the extension, its CSS section. The default styling is:

```css
@media print {
  body.watermark::before {
    content: "Confidential";
    font-size: 8em;
    text-transform: uppercase;
    color: rgba(255, 5, 5, 0.17);
    position: fixed;
    top: 50%;
    left: 50%;
    transform: translate(-50%, -50%) rotate(-45deg);
    z-index: 100;
  }
}
```

Be aware that when overriding styling you are free to modify CSS attributes but not selectors definition, they should remain the same as in the default styling:

```css
@media print {
  body.watermark::before {
    ...
  }
}
```


### Cut empty chapters
If you select this checkbox, empty chapters of any level will be excluded from being exported, like these selected in the screenshot:

![Cut empty chapters](docs/user_guide/img/cut_empty_chapters.png)

### Cut empty Workitem attributes
This option, which is on by default, tells PDF Exporter to exclude empty WorkItem attributes from the resulting PDF document. Empty Workitem attribute in Polarion document (tabular representation):

![Cut empty Workitem attributes before](docs/user_guide/img/cut_empty_wi_attr_before.png)

Excluded from the resulting PDF document:

![Cut empty Workitem attributes after](docs/user_guide/img/cut_empty_wi_attr_after.png)

Empty Workitem attribute in Polarion document (non-tabular representation):

![Cut empty Workitem attributes (non-tabular) before](docs/user_guide/img/cut_empty_wi_attr_non_tabular_before.png)

Also excluded from the resulting PDF document:

![Cut empty Workitem attributes (non-tabular) after](docs/user_guide/img/cut_empty_wi_attr_non_tabular_after.png)

### Cut local Polarion URLs
By default, all links to local Polarion resources are converted into internal anchors. If this checkbox is selected, links without a matching anchor will be removed and only their text will remain.

![Cut local Polarion URLs](docs/user_guide/img/cut_urls.png)

### Mark referenced Workitems
If you select this checkbox, referenced Workitems will have special styling (dashes on the left-hand side):

![Mark referenced Workitems](docs/user_guide/img/mark_referenced_wi.png)

### Specific higher level chapters
If you select this checkbox, an input field will appear where you can specify which high-level chapters (as comma-separated list of numbers) to be exported:

![Specific higher level chapters](docs/user_guide/img/specific_chapters.png)

### Metadata fields
The fields specified in this setting will be automatically embedded into the resulting PDF as metadata.

![Metadata fields](docs/user_guide/img/metadata_fields.png)

### Document language custom field (hyphenation)
The ID of the LiveDoc custom field that holds the document's language. Its value is used as-is as the
[ISO 639-1] language code (e.g. `de`, `en`, `fr`) and injected
into the HTML sent to WeasyPrint as the `<html lang="…">` attribute, which lets WeasyPrint hyphenate the text according
to that language. A common choice is the `docLanguage` custom field; leaving this setting empty disables language
injection, so the export keeps its default language.

The custom field may be a plain text field or an enumeration field. For an enumeration, the selected option's **ID**
is used as the language code, so the enum option IDs must be ISO 639-1 codes (their names may be anything, e.g.
*English*, *Deutsch*):

![Language enumeration](docs/user_guide/img/style_package_language_enum.png)

Note that setting the language only enables language-aware hyphenation; the hyphenation itself must be turned on in the
style package's CSS, for example:

```css
.content { hyphens: auto; }
```

![Document language custom field](docs/user_guide/img/style_package_document_language.png)

### Custom styles of numbered lists
If you select this checkbox, an input field will appear where you can override the default styles of numbered lists inlined in text. Shortcuts are used for simplicity:

| Shortcut | Value of ```list-style-type``` CSS property | Result               |
|----------|---------------------------------------------|----------------------|
| 1        | decimal                                     | 1..<br>2..           |
| a        | lower-alpha                                 | a..<br>b..<br>c..    |
| i        | lower-roman                                 | i..<br>ii..<br>iii.. |
| A        | upper-alpha                                 | A..<br>B..<br>C..    |
| I        | upper-roman                                 | I..<br>II..<br>III.. |

Default styles are ```1ai```. You can enter any combination, e.g. ```a1iAI```. The maximum depth of levels is 9. If you specify styles of less length, they will be repeated to form a length of 9. For example, if you enter `1ai`, the resulting styles will be ```1ai1ai1ai```.

### Localize enums
If you check this checkbox and select some non-English language from the appearing dropdown:

![Localize enums](docs/user_guide/img/localize_enums.png)

Enumeration values for which translations into the specified language are provided in the administration will be replaced by these translations in the resulting PDF document.

Enumeration values in Polarion document:

![Localize enums before](docs/user_guide/img/localize_enums_before.png)

As a result, they are replaced by their translations:

![Localize enums after](docs/user_guide/img/localize_enums_after.png)

### Specific Workitem roles
If you check this checkbox and select only certain roles of Workitem relations:

![Specific Workitem roles](docs/user_guide/img/specific_wi_roles.png)

...then among all possible Linked Workitems:

![Specific Workitem roles before 1](docs/user_guide/img/specific_wi_roles_before_1.png)

...will be taken only those which correspond to the selected roles (either both directions, or only direct ones, or only reverse ones, depending on selection in second dropdown):

![Specific Workitem roles before 2](docs/user_guide/img/specific_wi_roles_before_2.png)

And here is the resulting PDF document:

![Specific Workitem roles after](docs/user_guide/img/specific_wi_roles_after.png)

### Work items query
If you check this checkbox and enter a Lucene query in the appearing input field, only Workitems matching the query will be included in the exported document. Headings stay in the document regardless of the query as they are treated as structural elements:

![Work items query](docs/user_guide/img/work_items_query.png)

For example, the query `type:requirement` keeps only requirement Workitems and filters out the rest. The query syntax is the same as in the Polarion document URL filter (`?query=...`).

The default value for this filter can be defined per style package on the Style Packages administration page, so that the filter is applied automatically whenever that style package is selected. If both a default value and an explicit value in the export popup are provided, the explicit value wins.

The filter is available for Live Documents and Baseline Collections. In Baseline Collection bulk export the same query is applied to each Live Document in the collection; Rich Pages inside a collection ignore the work items query.

### File name
Here you can specify the resulting file name:

![File name](docs/user_guide/img/filename.png)

Note that the pre-generated value can be defined on the 'Filename' administration pane. In this section, you can configure a schema for the generation of the used PDF filename. Variables can be used as well. Each pane is designated for the particular document type:

![File name templates](docs/user_guide/img/filename_templates.png)

### Test Run attachments
Both options below belong to the export of a **Test Run**, the only document type exported with its attachments.
They are shown in the export dialog of a Test Run alone, and an export of a Live Document, a Live Report or a Wiki
page carries no attachments, whatever a style package says. On the Style Packages page they are grouped under the
same title.

#### Download attachments
Downloads attachments based on the custom boolean field. A test case value overrides the test-run setting.

![Download attachments](docs/user_guide/img/download_attachments.png)

By selecting this checkbox, you can:
  * set a mask for attachment file names that will be extracted from the current Test Run and downloaded along with the regular PDF file
  * enter a boolean testcase field ID - attachments will be downloaded only from the testcases which have True value in the provided field

#### Embed attachments into resulted PDF
By selecting this checkbox, the attachments of the current Test Run are embedded into the resulted PDF file as
embedded files instead of being downloaded next to it. The mask and the testcase field ID above say which
attachments are taken, exactly as they do for the download.

![Embed attachments](docs/user_guide/img/embed_attachments.png)

## Page breaks on Live Report page
It is possible to insert page breaks into Live Report pages using `Page Break` widget:

![Page Break Widget](docs/user_guide/img/page_break_widget.png)

Also, there is a configuration for the cases when landscape page more required (**Note**: this configuration will be applied for the pages exported by `Pdf-Exporter` only):

![Page Break Configuration](docs/user_guide/img/page_break_configuration.png)

## No Page Break of a work item
The presentation of a work item in a Live Document can ask for **No Page Break**, in the Configure Work Item
Presentation dialog of the document:

![No Page Break](docs/user_guide/img/no_page_break.png)

The exported PDF keeps such a work item on one page: it moves to the next page whole rather than being split. The
table of its attributes, as Status, Severity or Linked Work Items, belongs to it and moves with it.

A table in its content moves with it too, as long as the whole work item fits a page. A work item with both a table and
an image in its content is not measured before the export, so it is treated as one taller than a page.

A work item taller than a page cannot keep to one. It starts where it stands and is split where the page ends. A table
in its content then runs across pages, repeats its header, and keeps each row on one page.

## Bulk PDF Export
There is a possibility to export multiple documents in one run. This can be achieved with the help of a special widget:

![Bulk PDF Export widget](docs/user_guide/img/bulk_widget.png)

Open a project where you wish to do a bulk export. Open its Default Space in Documents & Pages and create a Live Report with the name "Bulk PDF Export". The newly created report will be opened in edit mode. Change its title to "Bulk PDF Export" or whatever value you wish, then place the cursor in a region you wish the widget to appear, choose "PDF Export" tag on "Widgets" sidebar on the right-hand side of the page, find the "Bulk PDF Export" widget there, and click it to add to the report. Then save the report clicking 💾 in the toolbar and then return to view mode by clicking the "Back" button.

As a result, you will see a table listing all Live Documents in the current project (with pagination). This widget is an extension of the standard Polarion table with a data set and can be configured in the similar way. For example, you can specify a Lucene query to narrow the list of displayed documents, to change the set of columns or to modify the sorting rule:

![Bulk PDF Export widget configuration](docs/user_guide/img/bulk_configuration.png)

When you are ready with filtering, sorting etc. of documents you can select multiple documents to be exported, ticking appropriate checkboxes and click Export to PDF button, a popup with export configuration will be opened. Select the appropriate configuration and click the Export button. A new popup will be opened showing progress of exporting. When the export is finished, click the Close button to hide the popup. You can also click the Stop button when the export is in progress. In this case, the document that is being exported at the moment will finish and the rest that were pending will be cancelled.

The report's own "Export to PDF" button, in the report toolbar or as the deprecated "Export to PDF Button" widget, can export the selection too. When rows are selected in a Bulk PDF Export widget, the button first asks what to export: the report itself (or the test run, on a test run page) or the selected items of that widget. The selection is preselected. Choose it and click Continue to get the widget's export popup, as if its own button was clicked. Without a selection, the button exports the report straight away.

## Export one widget of a Live Report
A widget of another extension can offer itself for export on its own. When a widget on a Live Report does that, the
report's own "Export to PDF" button first asks what to export: the report, or only that widget. The report is
preselected, unless a Bulk PDF Export widget has rows selected. Choose the widget and click Continue to get the usual
export popup. The PDF then holds the title of the report and that widget, at the full width of the page.

A report which shows nothing but that widget asks nothing: the button opens the export popup for the widget. One heading and
empty lines do not count: the PDF carries the title of the report in place of the heading. Any other text, a second
heading, a picture, a table or another widget on the report brings the question back.

### For widget developers
A widget offers itself while it is shown. A widget whose app uses
[react-sbb-polarion](https://github.com/SchweizerischeBundesbahnen/react-sbb-polarion) 2.6.0 or later calls its hook:

```tsx
import { useOfferForPdfExport } from '@sbb-polarion/react-sbb-polarion';

useOfferForPdfExport('Timesheet Report');
```

- The title is the name the choice shows: "Only Timesheet Report".
- An app shown in an iframe of the widget passes nothing more. The iframe is the widget's element then.
- A widget mounted in the report page passes a function that returns an element of the widget:
  `useOfferForPdfExport('Timesheet Report', () => element)`. An element in a shadow root works too.
- Outside React, `offerForPdfExport(title, anchor?)` does the same and returns what withdraws the offer.

A widget without the library adds an entry to a set on the top window itself:

```js
const top = window.top ?? window;
(top.__pdfExporterExportTargets ??= new top.Set()).add({
  title: 'Timesheet Report',
  anchor: () => element,
});
```

`anchor` returns an element of the widget on the report page, or `null` before the widget has rendered. A widget drawn
in an iframe returns the iframe: `() => window.frameElement`.

The widget needs no ID of its own. Polarion puts every widget of a report in an element of the class
`polarion-rp-widget-part`, and the export asks for the ID of that element.

An entry whose element has left the page is dropped. A widget therefore needs no clean-up when the user opens another
report.

The export does not capture the page in the browser. The server renders the report again, with only that widget kept:

1. Polarion calls `renderHtml` of the widget, with the target `PDF_EXPORT` and as the exporting user.
2. The PDF shows exactly the HTML that `renderHtml` returns.
3. WeasyPrint makes the PDF from it and runs no JavaScript.

What reaches the PDF:

- HTML built on the server: tables, text, images, inline SVG.
- Styles inline or in a `<style>` element of the returned HTML. The stylesheets of the page do not reach the PDF.
- Only the saved parameters of the widget and the query parameters of the page. Browser state, like a selection or an
  unsaved filter, does not.

What does not reach the PDF:

- Content that JavaScript adds in the browser, for example a React app or a chart drawn on a canvas.
- The content of an iframe.

A widget drawn in the browser needs HTML of its own for the PDF. Check the target in `renderHtml`:

```java
RichTextRenderTarget target = renderingContext.target();
if (target.isPdf() || target.isPrint()) {
    return staticHtml(renderingContext); // the content as plain HTML, without controls
}
```

To check a widget, export the whole report. The widget looks the same when it is exported alone, at the full width of
the page.
