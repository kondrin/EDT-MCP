Creates a folder inside an **Allowed root**, addressed as `<root>/<relative path>`, together with any missing folder above it. It is the structure step: lay out `extra/План/`, `extra/Обмен/Вход` or a directory for an external processing before any file goes into it.

Nothing here deletes, renames or empties anything. An existing folder is not an error — the call says it already exists and changes nothing.

## When to use
- When a folder must exist for something OTHER than a file this server writes: a directory a 1C client will drop exchange files into, a place a human will put material for the next session, or a skeleton you want visible in `list_allowed_root` before it fills.
- Before a batch of `write_allowed_file` calls, when you want the folders named in one answer rather than spread across several writes.
- To find out whether a path is writable, without writing a file into it.

`write_allowed_file` already creates the parent folders it needs and names them in its answer, so for the ordinary case of "put this file under a new folder" a single write call is enough — reaching for this tool first is only useful when the folder must exist on its own.

## Parameter details
- `path` — the folder to create, as `<root>` or `<root>/<new>/<deeper>`. Required.

## Limits
- The root itself must already exist: this tool creates folders **inside** a root, never the root, because the root is where the user's decision to open a folder to MCP lives.
- A path whose existing part is a FILE is refused, and nothing is created: `extra/Заметки.md/Подпапка` cannot become a folder, and the refusal leaves the file untouched.
- A created folder is re-checked against its root. If a level turns out to be a link or junction leading out, the write is refused and the folders this call made are removed again — the root stays the boundary, including for paths that did not exist when the call started.

## What the answer says
Either "The folder already exists; nothing was created." or the list of folders this call created, each as `<root>/<relative path>`. A folder on disk is named only by its root and relative path; the machine's path never reaches the client.

## Read next
`write_allowed_file` (a file into a folder), `list_allowed_root` (what is there now), `delete_allowed_file` (removing one file).
