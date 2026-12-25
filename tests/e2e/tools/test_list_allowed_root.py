"""
e2e tests for list_allowed_root (kind: read - it walks a folder under an Allowed root and never
touches the fixture project, so every test also asserts the project tree stayed clean).

The tool exists so a caller can plan a read or a write instead of guessing: what is in the folder,
how large each file is, and how deep the walk went. The promises these tests pin:

  - only what was asked for is walked: one level by default, deeper on request, and a nested file is
    absent from a shallow listing rather than quietly included.
  - directories are separated from files and both carry the facts a caller acts on - a file its byte
    size (compared against the file system's own number, not a repeated string), a folder none.
  - every location is printed as `<root>/<relative path>`: a root's folder never reaches the wire,
    including for a Cyrillic folder and file name, where an accidental absolute echo is easy to make.
  - paging is real: a page is a slice, the notice names the next offset, and the two pages together
    are the whole folder without overlap.
  - with no `path` the answer is the list of root NAMES and nothing else - the caller learns what it
    may address without learning where it lives.
  - a folder that is not there is refused; so is any location outside a root.
"""

import os
import tempfile

from harness import (
    call,
    assert_ok,
    assert_error,
    assert_contains,
    assert_not_contains,
    assert_error_quality,
    assert_no_diff,
    e2e_test,
    allowed_roots,
    rooted,
)


def _workdir():
    return tempfile.mkdtemp(prefix="edt_list_allowed_root_e2e_")


def _seed_tree(directory):
    """A two-level tree with a Cyrillic folder and file, and sizes that differ from each other."""
    files = {
        os.path.join(directory, "Корень.md"): "# план\n",
        os.path.join(directory, "Модуль.bsl"): "Процедура Тест()\r\nКонецПроцедуры\r\n",
        os.path.join(directory, "Подкаталог", "Вложенный.bsl"): "Глубже\n",
        os.path.join(directory, "Подкаталог", "ещё глубже", "Самоё.файт"): "x",
    }
    for path, body in files.items():
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "w", encoding="utf-8", newline="") as handle:
            handle.write(body)
    return files


def _list(path=None, **extra):
    arguments = {} if path is None else {"path": rooted(path)}
    arguments.update(extra)
    return call("list_allowed_root", arguments)


def _rows(text):
    """The listing's data rows as (location, type, bytes) triples."""
    rows = []
    for line in (text or "").splitlines():
        cells = [cell.strip() for cell in line.strip().strip("|").split("|")]
        if len(cells) >= 3 and cells[0] and not set(cells[0]) <= set("-") and cells[0] != "Location":
            rows.append((cells[0], cells[1], cells[2]))
    return rows


def _assert_no_folder_leaked(result, ctx):
    payload = (result.text or "") + str(result.structured or "")
    for _, folder in allowed_roots():
        assert_not_contains(payload, folder, ctx + ": a root's folder is never printed")


@e2e_test(tool="list_allowed_root", kind="read")
def test_lists_one_level_with_the_file_sizes_the_disk_agrees_with():
    directory = _workdir()
    seeded = _seed_tree(directory)
    result = _list(directory)
    assert_ok(result, "list_allowed_root")
    rows = {location: (kind, size) for location, kind, size in _rows(result.text)}
    names = [location.rsplit("/", 1)[-1] for location in rows]
    assert "Корень.md" in names and "Модуль.bsl" in names and "Подкаталог" in names, (
        "the first level must be listed: %r" % names)
    assert "Вложенный.bsl" not in names, "depth 1 must not walk into a subfolder: %r" % names
    for location, (kind, size) in rows.items():
        name = location.rsplit("/", 1)[-1]
        if kind == "dir":
            assert name == "Подкаталог", "only one folder is on this level: %r" % location
            continue
        expected = os.path.getsize(seeded[os.path.join(directory, name)])
        assert size == str(expected), "%s reports %s bytes, the disk says %d" % (name, size, expected)
    _assert_no_folder_leaked(result, "a Cyrillic listing")
    assert_no_diff("a root listing must not touch the project")


@e2e_test(tool="list_allowed_root", kind="read")
def test_depth_walks_deeper_and_directories_come_first():
    directory = _workdir()
    _seed_tree(directory)
    rows = _rows(_list(directory, depth=2).text)
    names = [location.rsplit("/", 1)[-1] for location, _, _ in rows]
    assert "Вложенный.bsl" in names, "depth 2 must reach the nested file: %r" % names
    assert "Самоё.файт" not in names, "depth 2 stops before the third level: %r" % names
    kinds = [kind for _, kind, _ in rows]
    first_file = kinds.index("file") if "file" in kinds else len(kinds)
    assert "dir" not in kinds[first_file:], "a directory row after the files breaks the stable order"
    assert_no_diff("a deeper listing must not touch the project")


@e2e_test(tool="list_allowed_root", kind="read")
def test_a_page_is_a_slice_and_the_notice_points_at_the_next_one():
    directory = _workdir()
    _seed_tree(directory)
    whole = [location for location, _, _ in _rows(_list(directory).text)]
    first_page = _rows(_list(directory, limit=1).text)
    assert len(first_page) == 1, "limit=1 is one row, got %r" % (first_page,)
    assert_contains(_list(directory, limit=1).text or "", "offset=1", "the notice names the next page")
    second_page = _rows(_list(directory, limit=1, offset=1).text)
    assert len(second_page) == 1, "the second page is one row, got %r" % (second_page,)
    assert first_page[0][0] != second_page[0][0], "the two pages repeat one entry"
    assert [row[0] for row in first_page + second_page] == whole[:2], (
        "pages are a slice of the same order, not a reshuffle")
    assert_no_diff("paging must not touch the project")


@e2e_test(tool="list_allowed_root", kind="read")
def test_without_path_it_answers_with_root_names_and_no_folders():
    result = _list()
    assert_ok(result, "list_allowed_root with no path")
    for name, folder in allowed_roots():
        assert_contains(result.text or "", name, "the root name is listed")
        assert_not_contains(result.text or "", folder, "its folder is not")
    assert_no_diff("listing names must not touch the project")


@e2e_test(tool="list_allowed_root", kind="read")
def test_a_missing_folder_and_an_outside_location_are_refused():
    directory = _workdir()
    missing = assert_error(_list(os.path.join(directory, "absent")), "a folder that is not there")
    assert_error_quality(missing, ctx="a missing folder")
    assert_no_diff("a refused listing must not touch the project")

    escaped = assert_error(call("list_allowed_root",
        {"path": allowed_roots()[0][0] + "/../edt-e2e-outside"}), "a location escaping its root")
    assert_contains(escaped, "path", "the refusal names its parameter")
    assert_no_diff("a refused location must not touch the project")
