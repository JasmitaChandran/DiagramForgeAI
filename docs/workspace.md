# Using DiagramForge AI

Open [the application](http://127.0.0.1:5173/) after starting the stack.
The [service map](http://127.0.0.1:5173/#/platform) still shows probe results.
The example on the landing page is an editable preview of a local template.
Move its components, switch templates and try zoom or fullscreen. Preview
changes stay in memory. Choose **Walk me through it** and then **Next step**
to see which two components are communicating. Try a different preview
template to follow a message or a browser request.

## Guided workspace

**Guided** opens by default. The numbered plan highlights the current task.
You can skip ahead once you have a saved diagram. On a phone, use **Open
navigation** at the top left to see the plan. Switch to **All tools** at
any time in the sidebar to show the original tool groups on the same page.
This browser remembers your choice. In the full-screen editor, **Workspace
menu** opens the project links and **Project dashboard** returns to the plan.

Start with your own requirements.

1. **Choose a project.** Click **Create your first project** and register, or
   use **Launch workspace** to log in. Choose **Create project** (or **New
   project**), enter a name in **Project name** and click **Create project**.
2. **Create a diagram.** Choose **Describe an idea → Write requirements**.
   Describe the users, actions and constraints in **System requirements**
   or choose an editable starting point. Optionally use **Add reference documents**, wait for
   indexing and choose **Continue to diagram**. Click **Generate proposal**.
   Use **Review requirements** to inspect gaps and review any fixes. When
   satisfied, choose **Approve and save → Create architecture**. You can
   dismiss the proposal instead. If local inference is unavailable, use
   **Back to starting options** and try the template walkthrough below.
3. **Edit and save.** Choose **Inspect**, select a component and change its
   **Display name** under **Properties**. Click **Save version**. With a
   saved connection, choose **Trace a request** to continue.
4. **Follow a request.** Name the action you want to trace. Choose connected endpoints
   under **Start at** and **End at**. Click **Use suggested path**, edit
   the labels, then choose **Preview playback** and **Save workflow**.
5. **Check the design.** Choose **Next · Check design** to inspect the health
   findings on main. Optionally open **Failure simulation** to try an outage.
6. **Export your work.** Choose **Next · Export**, select a saved version
   and choose an **Export format**. Use **Download Markdown** for a written
   guide or select PNG to download the diagram.

The prompt and style are stored per project in this tab until approval or
sign-out. Use **Return to request** on the dashboard to revisit a submitted
job. Switching navigation modes keeps the current page and its edits open.
Save edits before leaving a page.

## First diagram in five steps

To follow a fixed example without AI, use the web application template.

1. Sign in, choose **Create project** and enter a name.
   If you already have a project, use **New project**.
2. Choose **Learn with a template**. Keep **Web application**, enter an
   architecture name and click **Create architecture**.
3. Choose **Inspect**, rename Browser to “Client” and click **Save version**.
4. Choose **Trace a request**. Pick **Client** and **Database**, then choose
   **Use suggested path**. The steps follow Client → Application → Database.
   Name the workflow and label the steps “Submit data” and “Store data”. Leave the assumed latency blank.
5. Choose **Preview playback**, review the steps and **Save workflow**.
   To try the cache route instead, create a new workflow ending at Cache.
   The suggestions use the shortest directed path in the selected version,
   up to 40 steps. They illustrate your design and do not measure traffic.

You can also choose **Describe an idea** and try **Basic flow**,
**Live updates** or **Background tasks**. Each example fills the prompt for
you to edit. Generation starts only when you choose **Generate proposal**.
Use **Draw from scratch** for a blank canvas.

## Finding tools

Choose **All tools** in the sidebar for **Design**, **Check & improve** and
**History & docs**. Tools that need a saved diagram appear once one exists.
In either mode use **Find a tool** (⌘K or Ctrl+K) and search for a task
like “outage”, “retry” or “PDF”.
Press Enter for the first result or Tab to choose a different one.
Open **How to use this tool** for short, page-specific instructions.
Hide **Quick start** or dismiss the canvas guide when you no longer need
them. Reopen them with **Show quick start** on the dashboard or **Workspace
menu → Show canvas guide** in the editor. These preferences stay in this browser.

## First session

- **Register** registers a private account. **Launch workspace** opens login.
  Use at least 12 characters for the password. When signed in, choose
  **My projects** for the dashboard or **Design with AI** for generation.
- **Try demo** creates a separate random account, project and example architecture
  through the same backend as normal users. The demo password is discarded.
  Access ends when the session expires or the tab is closed. Synthetic records
  remain in the local databases. Use a regular account to revisit saved work.
- Project navigation scopes the dashboard, search, documents and editor. Use
  **New architecture** to start blank or with a template. Import accepts
  [schema version 1](../demo-data/orders.json). The name and description are
  editable on the dashboard. A project or architecture delete requires confirmation.
- **Knowledge base** uploads files or text, shows indexing state, searches
  evidence and opens cited excerpts. Reindex and delete act on a single
  document version. See [formats, limits and retention](knowledge.md).
- **Generate with AI** submits one retrieval-enabled job. **Review requirements**
  opens the compliance checks in the draft. Use **Review fix → Apply to draft**,
  inspect the updated diagram, then **Approve and save**. Leaving the page
  discards unsaved corrections to the original job result.
- **Requirements compliance** checks an existing architecture without generation.
  From the editor use **Workspace menu → Requirements compliance** for your current
  branch. Review the source and target, then **Approve and save version**.
  See [check scope and limitations](knowledge.md#requirements-compliance).
- **Evidence changes** checks a saved graph against delivery
  requirements. Review the affected links, citations and proposed decision
  before saving. The optional local review provides a recommendation and risk.

## Editing

Hover over an icon briefly or use Tab to focus its control for a short
description. Press Escape to dismiss the description without losing focus.

Click a library item or drag it onto the canvas. Move a node, select it and
change its properties. On phones, use the left and right panel buttons. The
Layers list in Properties also selects elements using the keyboard. Connect
components by dragging a source handle to a target, or select a node and use
**Connect to** in Properties. Select an edge to edit its protocol, criticality,
retry and failure handling. The group tool wraps selected nodes in a named frame.
Drag the frame to move members. Removing a group retains its nodes.

| Action | Shortcut |
| --- | --- |
| Find a tool | Ctrl / Cmd + K |
| Save a version | Ctrl / Cmd + S |
| Undo or redo | Ctrl / Cmd + Z or Shift + Ctrl / Cmd + Z |
| Select all components | Ctrl / Cmd + A |
| Extend selection | Ctrl / Cmd + click or Shift + drag |
| Duplicate or group | Ctrl / Cmd + D or G |
| Remove selection | Delete or Backspace |
| Fit graph | F |
| Exit canvas fullscreen | Escape |
| Show shortcuts | ? |

Choose **Download PNG** beside **Export graph** in the canvas toolbar to
download the entire diagram, including off-screen components, in a light
document layout. The image labels unsaved changes as a draft. Downloading
doesn't save edits or approve a proposal. Only saved canvas exports are
recorded in the documentation export history. The proposal review page
also offers **Download PNG**, and the static demo offers **PNG**.

Manual saves submit the whole graph with the last known revision. The
displayed v1 corresponds to API revision zero. If another writer saves first,
export the draft as JSON before reloading the newer server version. Local
undo and redo history is limited to 60 edits. Closing or reloading the tab
discards unsaved edits. Imported metadata not exposed by the property form is
preserved in JSON. See [data rules and limits](graph-api.md).

**Health issues** can validate the current draft. **Run analysis** works on
the saved nonempty graph. Results include node and edge counts and isolated
components. The Activity panel replays authorized server-sent events for the
latest submitted job on that revision in this tab. Version history follows
first-parent links and loads older snapshots on demand. The branch badge
opens [Version history](history.md) with the full timeline. Compare any two
snapshots side by side and filter changes by category. **Decision records**
supports manual entries, evidence links, AI drafts and revision history.
[Documentation](documentation.md) combines a saved version with source
citations, assessments and workflows. Select sections, then export or print.

## Boundaries

[Generate with AI](generation.md) proposes a new diagram using a local model.
The dashboard sidebar and the editor assistant link to the same page.
Approval creates a separate architecture. It keeps existing revisions intact.

[Modify with AI](changes.md) opens the latest saved version from the sidebar or
the editor assistant. Save canvas edits first. Review the highlighted diagrams,
inspect individual operations and compare caller paths before confirming.
Linked changes move together. Selecting a different subset refreshes both the
candidate diagram and deterministic report. The AI text describes the full request.

Open [Health report or Failure simulation](assessment.md) from the workspace
menu for deterministic checks on saved versions. Edit **Runtime metadata**
on nodes and **Analysis metadata** on edges before saving. The health report
includes the existing graph validation panel. The separate design heuristic
does not measure production reliability. Unrestricted conversational edits
and automatic fact checking remain unavailable. Imported decisions, proposals
and citation locators are readable.

[Architecture drift](exploration.md) shows declared configuration alongside
an intended saved version. Map service names, inspect findings and approve
a version-bound proposal from a supported selection. [Request flows](exploration.md)
lets you author and replay a proposed business workflow with branching, an
optional failure scenario and Mermaid export.

The browser stores the short-lived bearer token, login identity and recent
job IDs in tab-scoped session storage. Logout clears these and the query
cache. Appearance, canvas and guide preferences persist in local storage.
Use a trusted browser and a TLS endpoint before any remote use. User-supplied
text renders as text. No external model call, analytics or hosted font is needed.

The landing page links to the service map in the footer. The GitHub link opens GitHub’s
home page by default. To link a published project, set the public build argument
`VITE_GITHUB_URL` to its HTTPS GitHub URL in the root `.env` and rebuild the
frontend. Never put credentials in build arguments.
