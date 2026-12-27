# Architecture documentation

Open **Documentation** from the workspace menu. The version picker includes
saved versions from all branches. The selected version supplies the graph,
architecture metadata, requirements, accepted decisions and version ancestry.
Workflows appear when their definition references that version.

## Assemble the document

- **Edit requirements** on a branch head records functional and
  non-functional requirements in a new graph version. Approved AI generation
  also preserves the extracted user requirements. Older snapshots show a gap
  when they have no requirements data.
- The deterministic sections describe component responsibilities,
  technologies, directed interactions, ownership declarations, delivery
  policies, runtime assumptions and known risks. For example, database
  ownership comes from `configuration.owner`. A connection to a database
  identifies a caller. API interaction summaries list graph links and
  descriptions. Use project source material for actual route contracts.
- The default design audit runs on the selected snapshot. Add a failure
  scenario to run the same deterministic simulator used in Failure simulation.
  Its results describe the chosen fault and version.
- Attached references preserve document ID, revision and chunk ID. The
  preview loads up to eight indexed excerpts and verifies their revisions.
  **Retrieve evidence** adds up to eight authorized project passages. These
  are labelled as retrieved material for review. Open a citation to check the
  current excerpt.
- **Generate commentary** uses local Spring AI to pick an explanation focus
  for an existing component. Java loads the owned snapshot and supplies only
  verified counts. A closed output schema controls the available focus
  choices. Trusted templates render the explanation and recommendation, so
  model output cannot add endpoints, configurations or benchmark claims.

Select the sections to include in the preview and written exports.
Graph and diagram formats contain the full graph. The export filename,
content or diagram header carries the selected version UUID.

| Format | Content |
| --- | --- |
| Markdown | Selected sections and a Mermaid diagram block |
| HTML | Selected sections and an embedded vector diagram with print styles |
| PDF | Browser print dialog for the same HTML. Choose **Save as PDF** |
| Mermaid or PlantUML | Diagram source with protocol labels and a version identifier |
| SVG or PNG | Diagram with a visible version header |
| JSON | DiagramForge graph envelope with the source version UUID |

Text and PNG exports support copy and download. The export history records completed
client download preparations, clipboard actions and print invocations. The
browser controls the print destination and whether a file is actually saved.
The history stores action metadata rather than copies of the documents.

**Import architecture JSON** accepts the new envelope and existing version 1
exports. Import runs the usual graph validation and assigns a new local
version ID. The uploaded `versionId` is informational.

Export rendering runs in the browser. HTML is built from escaped text and
a fixed SVG vocabulary with no external references. Markdown data is encoded
as literal text and diagram languages use generated aliases and restricted
labels. The PDF path uses browser printing and needs no service or paid library.
