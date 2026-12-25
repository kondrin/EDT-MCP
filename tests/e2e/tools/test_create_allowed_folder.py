"""
e2e tests for create_allowed_folder (kind: action - it creates folders under an Allowed root and
never touches the fixture project, so every test also asserts the project tree stayed clean).

The tool is the structure step of the extra-data channel: a folder that must exist on its own, for
material this server will not write (an exchange directory a 1C client fills, a skeleton a human will
populate). The promises pinned here are the ones that keep it from becoming a way to scribble on the
file system:

  - it creates the missing levels of ONE path and reports them as '<root>/<relative path>' - the
    machine's folder never reaches the wire, in success or in refusal;
  - an existing folder is not an error and not a change: the answer says it already exists, and the
    folder's own metadata is untouched;
  - a path blocked by an existing FILE is refused and the file is left exactly as it was - the tool
    converts nothing;
  - nothing is created outside a root, so the boundary is the same one every other root-file tool
    uses, and a refused call leaves no half-made tree behind.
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
    return tempfile.mkdtemp(prefix="edt_create_allowed_folder_e2e_")


def _create(path):
    return call("create_allowed_folder", {"path": rooted(path)})


def _assert_no_folder_leaked(result, ctx):
    payload = (result.text or "") + str(result.structured or "")
    for _, folder in allowed_roots():
        assert_not_contains(payload, folder, ctx + ": a root's folder is never printed")


@e2e_test(tool="create_allowed_folder", kind="action")
def test_creates_the_chain_and_reports_every_level_it_made():
    directory = _workdir()
    target = os.path.join(directory, "Обмен", "Вход", "Архив")
    result = _create(target)
    assert_ok(result, "create_allowed_folder")
    assert_contains(result.text or "", "Created folders", "the answer says it created")
    for level in ("Обмен", "Вход", "Архив"):
        assert_contains(result.text or "", level, "the created level %s is named" % level)
    assert os.path.isdir(target), "the deepest folder exists on disk"
    _assert_no_folder_leaked(result, "a created chain")
    assert_no_diff("creating folders must not touch the project")


@e2e_test(tool="create_allowed_folder", kind="action")
def test_an_existing_folder_is_reported_and_left_untouched():
    directory = _workdir()
    existing = os.path.join(directory, "План")
    os.mkdir(existing)
    before = os.stat(existing).st_mtime_ns
    result = _create(existing)
    assert_ok(result, "an existing folder is not an error")
    assert_contains(result.text or "", "already exists", "the answer says nothing was made")
    assert os.stat(existing).st_mtime_ns == before, "the second call must not touch the folder"
    assert_no_diff("re-naming an existing folder must not touch the project")


@e2e_test(tool="create_allowed_folder", kind="action")
def test_a_path_blocked_by_a_file_is_refused_and_the_file_survives():
    directory = _workdir()
    blocker = os.path.join(directory, "занято.md")
    with open(blocker, "w", encoding="utf-8", newline="") as handle:
        handle.write("текст")
    refused = call("create_allowed_folder", {"path": rooted(blocker)})
    error = assert_error(refused, "a folder path through a file")
    assert_contains(error, "creates folders", "the refusal says what the tool does instead")
    assert_contains(error, "Nothing was created", "the refusal states the file system is unchanged")
    assert_error_quality(error, ctx="a path blocked by a file")
    with open(blocker, encoding="utf-8") as handle:
        assert handle.read() == "текст", "the blocking file must be untouched"
    assert_no_diff("a refused folder path must not touch the project")


@e2e_test(tool="create_allowed_folder", kind="action")
def test_a_location_outside_a_root_creates_nothing():
    first_root = allowed_roots()[0][0]
    for label, value in (
        ("absolute", os.path.join(tempfile.gettempdir(), "edt-e2e-outside-folder")),
        ("escaping", first_root + "/../edt-e2e-outside-folder"),
        ("unknown root", "e2e-no-such-root/inner"),
    ):
        refused = call("create_allowed_folder", {"path": value})
        error = assert_error(refused, "create by an " + label + " path")
        assert_contains(error, "path", "the refusal names its parameter")
        _assert_no_folder_leaked(refused, label)
    assert not os.path.exists(os.path.join(tempfile.gettempdir(), "edt-e2e-outside-folder")), \
        "an absolute path created a folder"
    assert_no_diff("a refused location must not touch the project")
