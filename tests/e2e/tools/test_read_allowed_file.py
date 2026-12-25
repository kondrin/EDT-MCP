"""
e2e tests for read_allowed_file (kind: read - it opens a file under an Allowed root and never
touches the fixture project, so every test also asserts the project tree stayed clean).

The tool is the file-level counterpart of `read_module_source`: no project, no model, no FQN - just
the bytes under a root name. What is contractually load-bearing on the wire:

  - the text arrives unchanged. The body is taken back off the wire, un-fenced, and compared with the
    bytes that were seeded: a Cyrillic module, a BOM that must NOT appear inside the body, a file
    whose last line has no terminator. A report that agreed with a wrong rendering would prove
    nothing, so the comparison is against what was put on disk.
  - the answer states the EOL it found (`crlf`, `lf`, `mixed`, `cr`) and whether the last line is
    terminated. Those are the facts a caller needs to write the file back byte-for-byte with
    `write_allowed_file`, which is the pair this tool exists to serve.
  - a windowed read returns the lines it promised, says how many of the total it shows, and names the
    next offset - the anti-cheat here is that a window must actually slice the text.
  - a file that is not text, or is not UTF-8, is refused as what it is rather than returned as
    replacement characters; a folder and a missing path are refused with the next step to take.
  - nothing on the wire names the folder behind a root, in success or in refusal.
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

MODULE = "Процедура Тест()\r\n    А = 1;\r\nКонецПроцедуры\r\n"


def _workdir():
    return tempfile.mkdtemp(prefix="edt_read_allowed_file_e2e_")


def _seed(directory, name, payload):
    path = os.path.join(directory, name)
    mode = "wb" if isinstance(payload, bytes) else "w"
    with open(path, mode, newline="") as handle:
        handle.write(payload)
    return path


def _read(path, **extra):
    arguments = {"path": rooted(path)}
    arguments.update(extra)
    return call("read_allowed_file", arguments)


def _assert_no_folder_leaked(result, ctx):
    payload = (result.text or "") + str(result.structured or "")
    for _, folder in allowed_roots():
        assert_not_contains(payload, folder, ctx + ": a root's folder is never printed")


def _body(text):
    """The fenced block's content, fence lines removed."""
    lines = (text or "").splitlines()
    open_at = next(i for i, line in enumerate(lines) if line.startswith("```"))
    close_at = next(i for i, line in enumerate(lines[open_at + 1:], open_at + 1)
                    if line.startswith("```"))
    return "\n".join(lines[open_at + 1:close_at])


@e2e_test(tool="read_allowed_file", kind="read")
def test_reads_a_cyrillic_module_exactly_as_stored():
    directory = _workdir()
    path = _seed(directory, "Модуль.bsl", MODULE)
    result = _read(path)
    assert_ok(result, "read_allowed_file")
    assert _body(result.text) == MODULE.rstrip("\r\n"), "the text must arrive line for line"
    assert_contains(result.text or "", "crlf line endings", "the endings the file actually has")
    assert_contains(result.text or "", "the last line is terminated", "the trailing break is stated")
    assert_not_contains(result.text or "", "byte-order mark", "a file without a mark does not claim one")
    _assert_no_folder_leaked(result, "a Cyrillic module")
    assert_no_diff("a root-file read must not touch the project")


@e2e_test(tool="read_allowed_file", kind="read")
def test_the_byte_order_mark_is_reported_and_not_shown_in_the_body():
    directory = _workdir()
    path = _seed(directory, "marked.bsl", b"\xef\xbb\xbf" + MODULE.encode("utf-8"))
    result = _read(path)
    assert_ok(result, "a module with the mark EDT writes")
    assert_contains(result.text or "", "byte-order mark", "the mark is reported as a fact about the file")
    assert_not_contains(_body(result.text), "\ufeff", "the mark is not smuggled into the text")
    assert _body(result.text) == MODULE.rstrip("\r\n"), "the text under the mark arrived unchanged"
    assert_no_diff("reading a marked file must not touch the project")


@e2e_test(tool="read_allowed_file", kind="read")
def test_an_unterminated_last_line_is_said_so():
    directory = _workdir()
    path = _seed(directory, "tail.txt", "first\nsecond")
    result = _read(path)
    assert_ok(result, "a file whose last line has no terminator")
    assert_contains(result.text or "", "the last line is not", "the missing terminator is stated")
    assert _body(result.text) == "first\nsecond", "the tail must not gain a phantom line"
    assert_no_diff("reading a tail file must not touch the project")


@e2e_test(tool="read_allowed_file", kind="read")
def test_mixed_line_endings_are_reported_as_mixed():
    directory = _workdir()
    path = _seed(directory, "mixed.txt", "a\r\nb\nc\r")
    result = _read(path)
    assert_ok(result, "a file that cannot decide its endings")
    assert_contains(result.text or "", "mixed", "one kind is not claimed for a mixed file")
    assert _body(result.text).splitlines() == ["a", "b", "c"], "all three lines are still there"
    assert_no_diff("reading a mixed file must not touch the project")


@e2e_test(tool="read_allowed_file", kind="read")
def test_a_window_returns_what_it_promised_and_names_the_next_one():
    directory = _workdir()
    body = "".join("line %d\n" % number for number in range(1, 51))
    path = _seed(directory, "long.txt", body)
    result = _read(path, offset=10, limit=5)
    assert_ok(result, "a windowed read")
    assert _body(result.text).splitlines() == ["line 11", "line 12", "line 13", "line 14", "line 15"], (
        "offset 10 + limit 5 is the eleventh through fifteenth line, not an arbitrary slice")
    assert_contains(result.text or "", "of 50 lines", "the total is the file's, not the page's")
    assert_contains(result.text or "", "offset=15", "the next window is named")
    assert_no_diff("a windowed read must not touch the project")


@e2e_test(tool="read_allowed_file", kind="read")
def test_binary_not_utf8_a_folder_and_a_missing_file_are_each_refused_by_name():
    directory = _workdir()
    binary = _seed(directory, "blob.bin", b"a\x00b")
    latin = _seed(directory, "ansi.txt", b"\xff\xfe\xc1\x41")
    os.mkdir(os.path.join(directory, "nested"))

    refused = assert_error(_read(binary), "a file holding a NUL byte")
    assert_contains(refused, "not text", "it is named as what it is")

    refused = assert_error(_read(latin), "bytes that are not UTF-8")
    assert_contains(refused, "UTF-8", "the encoding that failed is named")
    assert_error_quality(refused, ctx="a non-UTF-8 refusal")

    folder = assert_error(_read(os.path.join(directory, "nested")), "a folder")
    assert_contains(folder, "list_allowed_root", "the refusal points at the tool that lists folders")

    missing = assert_error(_read(os.path.join(directory, "absent.txt")), "a file that is not there")
    assert_contains(missing, "no file", "the refusal says it is missing")
    assert_no_diff("a refused read must not touch the project")


@e2e_test(tool="read_allowed_file", kind="read")
def test_a_location_outside_a_root_is_refused_without_echoing_it():
    first_root = allowed_roots()[0][0]
    for label, value in (
        ("absolute", os.path.join(tempfile.gettempdir(), "windows.ini")),
        ("escaping", first_root + "/../edt-e2e-outside.txt"),
        ("unknown root", "e2e-no-such-root/x.txt"),
    ):
        refused = call("read_allowed_file", {"path": value})
        error = assert_error(refused, "read by an " + label + " path")
        assert_contains(error, "path", "the refusal names its parameter")
        _assert_no_folder_leaked(refused, label)
    assert_no_diff("a refused location must not touch the project")
