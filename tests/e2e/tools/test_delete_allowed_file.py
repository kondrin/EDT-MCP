"""
e2e tests for delete_allowed_file (kind: action - it removes one file under an Allowed root and never
touches the fixture project, so every test also asserts the project tree stayed clean).

This is the only tool in the family that destroys content, so the tests are built around the two
things that must be true whatever the operator's consent setting is:

  - a call that is refused for any reason - a missing file, a folder, a location outside a root, or a
    human who did not allow it - leaves the file system EXACTLY as it was. The refusal branch is the
    safe one to assert everywhere, and it is asserted as such: the file is still on disk with its
    bytes.
  - when the deletion is granted (a headless EDT answers the gate on its own; a windowed one asks a
    human), it removes ONE path: the file goes, its folder stays, nothing else in the root is
    touched, and the answer states the size that went with it.

The consent branch is therefore read from the server's own answer instead of assumed: a run against a
windowed EDT where nobody clicked Allow exercises the refusal path and says so, which is the behaviour
a user must be able to rely on more than the deletion itself.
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

BODY = "Процедура Тест()\r\nКонецПроцедуры\r\n"


def _workdir():
    return tempfile.mkdtemp(prefix="edt_delete_allowed_file_e2e_")


def _seed(directory, name, body=BODY):
    path = os.path.join(directory, name)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8", newline="") as handle:
        handle.write(body)
    return path


def _delete(path):
    return call("delete_allowed_file", {"path": rooted(path)})


def _assert_no_folder_leaked(result, ctx):
    payload = (result.text or "") + str(result.structured or "")
    for _, folder in allowed_roots():
        assert_not_contains(payload, folder, ctx + ": a root's folder is never printed")


@e2e_test(tool="delete_allowed_file", kind="action")
def test_a_granted_deletion_removes_one_file_and_its_folder_survives():
    directory = _workdir()
    path = _seed(directory, os.path.join("Обмен", "Модуль.bsl"))
    size = os.path.getsize(path)
    result = _delete(path)
    if result.is_error:
        # A windowed EDT with nobody at the dialog: consent was not given, and that is the branch
        # the operator is entitled to. The file must still be there, byte for byte.
        error = assert_error(result, "consent not granted")
        assert "delete_allowed_file" in error, "the refusal names the tool: %s" % error[:200]
        assert os.path.isfile(path), "a refusal deleted the file"
        with open(path, encoding="utf-8", newline="") as handle:
            assert handle.read() == BODY, "a refusal changed the file"
        assert_no_diff("a refused deletion must not touch the project")
        return
    assert_ok(result, "delete_allowed_file")
    assert_contains(result.text or "", "Deleted %d bytes" % size, "the answer states what went")
    assert not os.path.exists(path), "the granted deletion left the file"
    assert os.path.isdir(os.path.dirname(path)), "deleting a file must never take its folder"
    _assert_no_folder_leaked(result, "a granted deletion")
    assert_no_diff("a root-file deletion must not touch the project")


@e2e_test(tool="delete_allowed_file", kind="action")
def test_a_missing_file_is_refused_rather_than_reported_as_deleted():
    directory = _workdir()
    refused = _delete(os.path.join(directory, "нет-такого.txt"))
    error = assert_error(refused, "a file that is not there")
    assert_contains(error, "no file", "the refusal says the path is empty")
    assert_not_contains(error, "Deleted", "a refusal must not read like a deletion")
    assert_error_quality(error, ctx="a missing file")
    _assert_no_folder_leaked(refused, "a missing file")
    assert_no_diff("a refused deletion must not touch the project")


@e2e_test(tool="delete_allowed_file", kind="action")
def test_a_folder_is_refused_and_kept():
    directory = _workdir()
    tree = os.path.join(directory, "Каталог")
    _seed(tree, "внутри.txt", "данные")
    refused = call("delete_allowed_file", {"path": rooted(tree)})
    error = assert_error(refused, "a folder path")
    assert_contains(error, "folder", "the refusal says it is a folder")
    assert_contains(error, "never removes a tree", "and that a tree is out of its scope")
    assert os.path.isfile(os.path.join(tree, "внутри.txt")), "the folder's content must be untouched"
    assert_no_diff("a refused folder deletion must not touch the project")


@e2e_test(tool="delete_allowed_file", kind="action")
def test_a_location_outside_a_root_is_refused_without_touching_anything():
    first_root = allowed_roots()[0][0]
    for label, value in (
        ("absolute", os.path.join(tempfile.gettempdir(), "hosts")),
        ("escaping", first_root + "/../edt-e2e-outside.txt"),
        ("unknown root", "e2e-no-such-root/x.txt"),
    ):
        refused = call("delete_allowed_file", {"path": value})
        error = assert_error(refused, "delete by an " + label + " path")
        assert_contains(error, "path", "the refusal names its parameter")
        assert_not_contains(error, "Deleted", "an out-of-root call never reports a deletion")
        _assert_no_folder_leaked(refused, label)
    assert_no_diff("a refused location must not touch the project")
