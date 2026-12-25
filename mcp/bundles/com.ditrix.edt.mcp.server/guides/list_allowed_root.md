Lists the files and folders inside one **Allowed root** — the named folders outside a project that the user configured in `Preferences > MCP Server > General`. It is the discovery step before `read_allowed_file` and `write_allowed_file`: sizes, modification times and structure, so a call that would be refused for size or for a missing folder is seen coming.

It never prints a folder on this machine. Every entry is addressed as `<root>/<relative path>`, which is also what you pass back.

## When to use
- Before reading or writing a file under a root, to see what is there and how large it is.
- When a call refused a location and the answer named no root: `list_allowed_root()` with no `path` answers with the root names that ARE configured.
- To check that a file you wrote landed where you expected, with the size you expected.

## What it does not do
- It does not search content (that is `search_in_code`, for a project), and it does not read the file — only names, sizes and times.
- It does not follow a symbolic link or junction: the entry is listed and marked `(link)`, and nothing below it is walked. Reading through it is refused by `AllowedRoots`, not by this tool.
- It does not touch a project's files. Inside a project use `list_modules` and `read_module_source`, which address metadata rather than paths.

## Parameter details
- `path` — the folder to list, as `<root>` or `<root>/subfolder`. Empty lists the configured root names instead of any folder.
- `depth` — how many levels below that folder to walk, 1 to 8, default 1. One level is enough to plan a read; go deeper only when the shape is the question.
- `offset` — zero-based first entry of the page, default 0.
- `limit` — entries per page, default 100, at most 1000.

## Output
A Markdown table of `Location | Type | Bytes | Modified`, directories first and then by name, so two calls on an unchanged folder print the same order. The notice after the table says when the page is not the whole folder and what `offset` continues it.

## Limits
A listing stops at 5000 entries and says so: a folder that deep is not a data directory, and a page of it would cost more context than it gives.

## Read next
`read_allowed_file`, `write_allowed_file`, `get_server_status` (the root names, among the rest of the server state).
