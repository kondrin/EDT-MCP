"""
e2e tests for write_allowed_file (kind: action - it writes files under an Allowed root, OUTSIDE the
fixture project, so every test also asserts the project tree stayed clean).

The tool is the write half of the "extra data folder" channel (#1435): text material an assistant
produces for the user to keep next to, but not inside, a configuration. What is contractually load-
bearing is not the write itself but the three things that surround it:

  - a path that already holds a file is NOT touched until the caller says `allowReplace=true`, and
    the refusal leaves the previous bytes exactly as they were. A create and a replacement are not
    the same request by default.
  - only text suffixes are accepted. A refused executable leaves NO file at all - not an empty one,
    not a renamed one - because the point of the list is that this tool cannot put a runnable file
    in a folder the user gave it.
  - nothing in an answer or a refusal prints the folder behind a root name: the location is echoed
    back as `<root>/<relative path>`, the only spelling the tool accepts.

The byte-level promises (UTF-8, no BOM added, a replacement keeps the mark the file already
carried, line endings sent as given) are asserted against the file on disk, not against the tool's
own report - a report that agreed with a wrong file would prove nothing.
"""

import os
import tempfile

from harness import (
    E2ESkip,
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

MODULE = "Процедура Тест()\r\nКонецПроцедуры\r\n"


def _workdir():
    # A fresh mkdtemp under the OS temp root, outside the repository: the write can never land in
    # the fixture project, and no earlier test's files are in the listing.
    return tempfile.mkdtemp(prefix="edt_write_allowed_file_e2e_")


def _read_bytes(path):
    with open(path, "rb") as f:
        return f.read()


def _write(path, content, allow_replace=None):
    arguments = {"path": rooted(path), "content": content}
    if allow_replace is not None:
        arguments["allowReplace"] = allow_replace
    return call("write_allowed_file", arguments)


def _assert_no_folder_leaked(result, ctx):
    payload = (result.text or "") + str(result.structured or "")
    for _, folder in allowed_roots():
        assert_not_contains(payload, folder, ctx + ": a root's folder is never printed")


def _require_bsl_writable():
    """Writable extensions is EMPTY by default, so a stand that never set it cannot exercise writes.

    Probes once per test by writing a probe file: a success means the field lets `.bsl` through, and
    any refusal is a configuration fact about the stand, not a defect in the tool - so the test says
    what to set instead of failing.
    """
    probe = os.path.join(_workdir(), "probe.bsl")
    result = _write(probe, "probe\n")
    if result.is_error:
        raise E2ESkip(
            "this stand's Writable extensions does not allow .bsl (EDT Preferences > MCP Server,"
            " or EDT_MCP_WRITABLE_EXTENSIONS for a headless stand); refusal was: %s"
            % result.error_text()[:200])
    return probe


@e2e_test(tool="write_allowed_file", kind="action")
def test_creates_a_file_with_the_exact_bytes():
    _require_bsl_writable()
    directory = _workdir()
    target = os.path.join(directory, "МодульБСЛ.bsl")
    result = _write(target, MODULE)
    assert_ok(result, "write_allowed_file create")
    assert_contains(result.text or "", "Created", "the answer says what it did")
    _assert_no_folder_leaked(result, "create")
    with open(target, "rb") as f:
        assert f.read() == MODULE.encode("utf-8"), "the file holds the text as sent, byte for byte"
    assert_no_diff("a root-file write must not touch the project")


@e2e_test(tool="write_allowed_file", kind="action")
def test_replacement_is_refused_until_the_call_says_so():
    _require_bsl_writable()
    directory = _workdir()
    target = os.path.join(directory, "notes.md")
    assert_ok(_write(target, "first\n"), "seeding write")
    refused = _write(target, "second\n")
    error = assert_error(refused, "a second create must be refused")
    assert_contains(error, "allowReplace", "the refusal names the way through")
    assert_error_quality(error, names=["allowReplace"], ctx="replacement refusal")
    _assert_no_folder_leaked(refused, "refused replacement")
    with open(target, "rb") as f:
        assert f.read() == b"first\n", "the refused call left the previous content intact"

    allowed = _write(target, "second\n", allow_replace=True)
    assert_ok(allowed, "write_allowed_file with allowReplace")
    assert_contains(allowed.text or "", "Replaced", "the answer says it replaced")
    with open(target, "rb") as f:
        assert f.read() == b"second\n", "the allowed replacement landed"
    assert_no_diff("a root-file replacement must not touch the project")


@e2e_test(tool="write_allowed_file", kind="action")
def test_a_replacement_keeps_the_byte_order_mark_the_file_had():
    _require_bsl_writable()
    directory = _workdir()
    target = os.path.join(directory, "module.bsl")
    with open(target, "wb") as f:
        f.write(b"\xef\xbb\xbf" + b"old\r\n")
    assert_ok(_write(target, "new\r\n", allow_replace=True), "replacement of a marked module")
    assert _read_bytes(target) == b"\xef\xbb\xbfnew\r\n", (
        "an EDT module without its BOM is a different file to the platform; the mark must survive")
    assert_no_diff("a marked replacement must not touch the project")


@e2e_test(tool="write_allowed_file", kind="action")
def test_an_executable_is_never_written_and_leaves_no_file():
    _require_bsl_writable()
    directory = _workdir()
    for name in ("setup.bat", "run.ps1", "tool.exe", "start.cmd", "module.jar", "hook.dll"):
        target = os.path.join(directory, name)
        refused = _write(target, "echo hi\n")
        error = assert_error(refused, "write of " + name)
        assert_contains(error, "nothing was written", "the refusal says nothing happened")
        assert_contains(error, "never writes", "an executable is a floor, not a preference")
        assert not os.path.exists(target), "%s was refused yet something is on disk" % name
        _assert_no_folder_leaked(refused, "refused " + name)
    # A name without an extension is its own problem, and the answer says which.
    nameless = os.path.join(directory, "installer")
    error = assert_error(_write(nameless, "echo hi\n"), "write of a name with no extension")
    assert_contains(error, "has no extension", "the refusal names the missing extension")
    assert_contains(error, "Writable extensions", "and points at the setting that decides the rest")
    assert not os.path.exists(nameless), "a refused nameless write left a file"
    assert_no_diff("refused writes must not touch the project")


@e2e_test(tool="write_allowed_file", kind="action")
def test_an_unlisted_extension_is_refused_with_the_list_that_is_allowed():
    _require_bsl_writable()
    directory = _workdir()
    target = os.path.join(directory, "отчёт.xlsx")
    refused = _write(target, "данные\n")
    error = assert_error(refused, "a type the user did not list")
    assert_contains(error, "cannot write", "the refusal says it cannot do this")
    assert_contains(error, ".xlsx", "it names the extension that was refused")
    assert_contains(error, "Writable extensions", "it names the setting that owns the decision")
    assert_not_contains(error, directory, "the refusal prints no folder")
    assert not os.path.exists(target), "an unlisted type left a file"
    assert_no_diff("an unlisted write must not touch the project")


@e2e_test(tool="write_allowed_file", kind="action")
def test_a_location_outside_a_root_is_refused_and_nothing_lands():
    _require_bsl_writable()
    directory = _workdir()
    first_root = allowed_roots()[0][0]
    for label, value in (
        ("absolute", os.path.join(directory, "escape.bsl")),
        ("escaping", first_root + "/../edt-e2e-outside.bsl"),
        ("unknown root", "e2e-no-such-root/inside.bsl"),
    ):
        refused = call("write_allowed_file", {"path": value, "content": "x\n"})
        error = assert_error(refused, "write by an " + label + " path")
        assert_error_quality(error, names=["path"], ctx=label + " refusal")
        _assert_no_folder_leaked(refused, label)
    assert not os.path.exists(os.path.join(directory, "escape.bsl")), "an absolute path wrote a file"
    assert_no_diff("refused locations must not touch the project")


@e2e_test(tool="write_allowed_file", kind="action")
def test_a_missing_parent_folder_is_created_and_named():
    _require_bsl_writable()
    directory = _workdir()
    target = os.path.join(directory, "Подсистема", "Вложенный", "Модуль.bsl")
    answer = _write(target, "Тест\n")
    assert_ok(answer, "write into folders that do not exist yet")
    assert_contains(answer.text or "", "Created folders", "the answer names what it made")
    assert_contains(answer.text or "", "Подсистема", "the created folder is named as a root location")
    assert_contains(answer.text or "", "Вложенный", "every created level is named")
    assert os.path.isfile(target), "the file landed where the call said"
    assert_no_diff("creating folders must not touch the project")


@e2e_test(tool="write_allowed_file", kind="action")
def test_a_path_blocked_by_an_existing_file_is_refused():
    _require_bsl_writable()
    directory = _workdir()
    blocker = os.path.join(directory, "занято.md")
    with open(blocker, "w", encoding="utf-8", newline="") as handle:
        handle.write("x")
    refused = _write(os.path.join(blocker, "внутри.bsl"), "y\n")
    error = assert_error(refused, "a folder path through a file")
    assert_contains(error, "nothing was written", "the refusal says nothing happened")
    assert _read_bytes(blocker) == b"x", "the file that blocked the path must be untouched"
    assert_no_diff("a refused folder path must not touch the project")


@e2e_test(tool="write_allowed_file", kind="action")
def test_an_empty_content_writes_an_empty_file():
    _require_bsl_writable()
    directory = _workdir()
    target = os.path.join(directory, "cleared.txt")
    assert_ok(_write(target, "text\n"), "seeding write")
    assert_ok(_write(target, "", allow_replace=True), "clearing write")
    assert _read_bytes(target) == b"", "an empty content must clear the file, not delete it"
    assert os.path.exists(target), "clearing a file must not remove it"
    assert_no_diff("clearing a root file must not touch the project")
