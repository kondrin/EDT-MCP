Deletes a folder created **inside** an Allowed root — the counterpart of `create_allowed_folder`, and the only tool here that removes more than one file. It asks first, and it refuses two things outright: the root itself, and anything that is an EDT project.

## When to use
- To clear an exchange or staging layout you made earlier: a run's output directory, a scratch tree of generated files.
- To undo a folder `create_allowed_folder` made when the plan changed.

## What it will not delete
- **A root.** The root is the user's decision about what MCP may reach; a call naming `extra` itself is refused before anything is counted. Only folders below a root are targets.
- **A project.** A folder holding EDT's project descriptors is refused with a pointer to `delete_project`, which knows about the workspace, the git binding and the infobase. A path-based tool must not be a way around those checks.
- **A link.** A symbolic link or junction is not a folder of this root; removing it would take the handle and leave the target, which is the worst of both. It is refused.

## Empty and recursive
A non-empty folder is refused unless the call says `recursive=true`, and the consent preview counts what would go — files, folders and total bytes — so the human approves a known quantity. There is no cap bypass and no "delete deeper than N levels": one folder, everything below it, or nothing at all.

## Consent
In windowed EDT the call stops at a dialog showing the location as `<root>/<relative path>` and the counted contents. Refusal, timeout or an unattended windowed session deletes nothing and says so. A headless EDT answers the gate on its own, like every other gated tool.

The count for the dialog and the count for the report are produced by the same walk of the same folder; the inventory is re-checked before the delete, so a folder that grew or vanished in between is refused rather than half-removed.

## Parameter details
- `path` — the folder to delete, as `<root>/<relative path>`. Required.
- `recursive` — remove the folder together with everything below it. Default `false`, which refuses a non-empty folder.

## Limits
A folder with 5000 entries or more is refused rather than removed piecemeal: that is not a scratch directory, and a call that grinds through it cannot be judged from one preview.

## Read next
`create_allowed_folder`, `delete_allowed_file` (one file, when that is all that is too much), `list_allowed_root` (see the tree first).
