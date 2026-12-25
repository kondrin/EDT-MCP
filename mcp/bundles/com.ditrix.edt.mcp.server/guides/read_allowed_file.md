Reads one UTF-8 text file inside an **Allowed root**, addressed as `<root>/<relative path>`. This is the file-level counterpart of `read_module_source`: it reads what is on disk, without a project, without the model, and without knowing what kind of file it is.

## When to use
- To read the extra data a user keeps outside the configuration: notes, plans, generated `.bsl` fragments, a CSV to be pasted into a table.
- To read back a file after `write_allowed_file`, when the exact bytes matter.
- To look at a file the project does not contain and `read_module_source` therefore cannot address.

## What the answer tells you about the bytes
The header line states the line endings (`crlf`, `lf`, `mixed` or `none`), whether the file starts with a UTF-8 byte-order mark, the size and how many of its lines you are seeing. Both facts decide what a later write must send: an EDT module on Windows is usually UTF-8 **with** a BOM and CRLF, and text pasted from a browser is usually LF. The lines themselves are returned exactly as stored — nothing is trimmed, re-indented or re-encoded.

## Parameter details
- `path` — the file, as `<root>/<relative path>`. Required.
- `offset` — zero-based first line, default 0. Use it with `limit` to walk a long file.
- `limit` — how many lines to return. Without it the call returns the whole file when that fits, and refuses when it does not.

## Limits
A file over 1 MiB or over 2000 lines is not returned whole: the refusal states the size and line count and asks for `offset` and `limit`. A file over 8 MiB is not read at all. A file that is not valid UTF-8, or that contains a NUL byte, is refused as what it is — a binary. Convert it first, or read it with a tool meant for that format.

## Refusals
A location outside its root, an absolute path, `~`, a network share or a device path is refused by `AllowedRoots` before anything is opened, and the refusal never echoes the forbidden spelling. A symlink or junction that leads out of the root is refused too: the check is made on the real location, not on the name.

## Read next
`list_allowed_root` (what is in there), `write_allowed_file` (putting text back).
