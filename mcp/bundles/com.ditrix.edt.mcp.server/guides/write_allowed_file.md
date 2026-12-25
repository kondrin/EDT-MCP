Writes one whole text file inside an **Allowed root**, addressed as `<root>/<relative path>`. The counterpart of `read_allowed_file`: this is the channel by which an assistant leaves material the user asked for — a generated `.bsl` fragment, a plan, a CSV — in a folder the user chose, outside the configuration.

It writes the file as it was given, byte for byte, in UTF-8. It does not reformat, re-encode, trim or re-indent, and it does not add a trailing newline it was not asked for.

## When to use
- To create a file the user asked for in their extra-data folder.
- To replace a file after reading it with `read_allowed_file`, sending back the same line endings and byte-order mark.

## Creating and replacing
A path that already holds a file is refused until the call says `allowReplace=true`. That is the whole point of the parameter: a create is additive and safe, a replacement destroys what was there, and the two must not be the same request by default. Nothing in this tool deletes a file.

A missing parent folder is created, as every other writer under a root does, and the answer names the folders it made — a typo in a path costs a new folder, so the write says so instead of hiding it. What it will not do is create through something that already exists as a file, or write into a folder that leads outside the root: a level that turns out to be a link out of the root is refused, and the folders this call made are removed again.

## Accepted file types
The file name must carry an extension, and that extension must be one the user listed in **Writable extensions** (`Preferences > MCP Server > General`, comma-separated; a headless EDT reads `EDT_MCP_WRITABLE_EXTENSIONS`). The shipped default is `bsl, md, txt, properties, json, xml, ini, csv`. Clearing the field is a real switch: with it empty, nothing can be written, and every refusal says so instead of guessing a type.

Under that setting sits a floor the setting cannot raise: executables, script hosts, installers and shortcuts — `.bat`, `.cmd`, `.ps1`, `.vbs`, `.js`, `.exe`, `.dll`, `.msi`, `.jar`, `.hta`, `.lnk`, the compiled 1C external-component forms — are refused even when a user lists them, because one mistyped token must not turn a data folder into a folder something can be made to run from. Such a file belongs on disk through the user's own hands, not through MCP.

## Parameter details
- `path` — the file, as `<root>/<relative path>`. Required.
- `content` — the whole new text of the file. Required; an empty string is a valid way to write an empty file, so "clear this file" is an ordinary call rather than a delete.
- `allowReplace` — replace the file already at this path. Default `false`, which refuses when something is there.

## How the write lands
The bytes go to a temporary file in the same folder and are moved onto the target in one step (atomically where the file system allows). A reader therefore sees the old file or the new one, never half of either. The target's location is re-checked against its root immediately before the move, so a root that became a link or a junction between the call and the write cannot redirect it. Replacing keeps the byte-order mark the file already had, because an EDT module without its BOM is a different file to the platform.

## Limits
The content is capped at 2 MiB of UTF-8; a larger text is refused rather than split silently.

## Read next
`read_allowed_file` (read before you replace), `list_allowed_root` (what is already there).
