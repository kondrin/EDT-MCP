Deletes ONE file inside an **Allowed root**, addressed as `<root>/<relative path>`. This is the only tool in the family that destroys something, and it is written that way: one path in, that file gone, nothing else touched.

## What is not here
- **No folder is ever removed.** A path naming a folder is refused. An empty folder stays; there is no `delete_allowed_folder`, and this tool does not grow into one, because removing a tree is a larger claim than the single path a call carries.
- **No recursion, no wildcards, no patterns.** One exact path per call. A batch means several calls, each with its own preview.
- **No undo and no revision.** This server does not delete to a recycle bin, does not keep a copy, and EDT's local history does not cover files outside a project. Once it is gone, recovering it means the user's own backup.

## Consent
In windowed EDT the call stops at a confirmation dialog that shows the location as `<root>/<relative path>` and the file's size, and waits for a human. Refusal, timeout or an unattended windowed session deletes nothing and says so. A headless EDT (the stdio host) is operator-controlled and answers on its own, like every other gated tool — see the consent level in `Preferences > MCP Server`.

The preview is built from the file that is actually there, and the delete re-checks before removing: a file that vanished or changed kind between the two is refused rather than deleted blind.

## Parameter details
- `path` — the single file to delete, as `<root>/<relative path>`. Required.

## Limits
- A missing file is refused ("There is no file at …"), not reported as a successful no-op: a typo must not look like a completed deletion.
- The location is re-verified inside its root immediately before the delete, by name and by real location, so a root that became a link since the call started cannot send the delete somewhere else.
- Nothing about the file's type is checked, unlike `write_allowed_file`: deletion can only reduce what is in the folder, and refusing to delete a `.bat` the user asked to clean up would be a worse trap than deleting it.

## What the answer says
`Deleted <N> bytes.` with the location as `<root>/<relative path>`, and the note that the content is not recoverable through this server. `list_allowed_root` then no longer shows the file.

## Read next
`read_allowed_file` (see what you are about to lose), `list_allowed_root` (what is in the folder), `write_allowed_file` with an empty `content` — which clears a file while keeping it, when keeping the file was the point.
