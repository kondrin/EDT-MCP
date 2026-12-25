"""
e2e tests for delete_allowed_folder (kind: action - it removes folders under an Allowed root and
never touches the fixture project, so every test also asserts the project tree stayed clean).

The tool is the undo of `create_allowed_folder`, and its whole design is the line between "clear the
scratch layout you made" and "delete things the user did not offer it". What is pinned here is that
line, on the wire:

  - an Allowed ROOT is never a target, recursive or not: the refusal says so before any question is
    asked, and the folder tree of the root is unchanged;
  - a non-empty folder is refused until the call says `recursive=true`, and the refusal counts what
    is inside, so the caller cannot claim it did not know;
  - a granted recursive delete removes exactly the addressed tree: the folder and everything below
    it go, the root and its siblings stay;
  - a refusal of any kind - not empty without the flag, an out-of-root path, a missing folder, a
    human who did not allow it - leaves the file system as it was. Where the verdict belongs to a
    human (a windowed EDT with no answer at the dialog) the test asserts the SURVIVAL, which is the
    behaviour that must hold on any stand.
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
    return tempfile.mkdtemp(prefix="edt_delete_allowed_folder_e2e_")


def _seed_tree(directory):
    os.makedirs(os.path.join(directory, "Подкаталог", "внутри"), exist_ok=True)
    for rel, body in (("один.txt", "12345"),
                      ("Подкаталог/два.txt", "678"),
                      ("Подкаталог/внутри/три.md", "#")):
        with open(os.path.join(directory, rel), "w", encoding="utf-8", newline="") as handle:
            handle.write(body)


def _delete(path, recursive=None):
    arguments = {"path": rooted(path)}
    if recursive is not None:
        arguments["recursive"] = recursive
    return call("delete_allowed_folder", arguments)


def _assert_no_folder_leaked(result, ctx):
    payload = (result.text or "") + str(result.structured or "")
    for _, folder in allowed_roots():
        assert_not_contains(payload, folder, ctx + ": a root's folder is never printed")


def _walk_files(root):
    found = []
    for base, _, names in os.walk(root):
        found.extend(os.path.join(base, name) for name in names)
    return found


@e2e_test(tool="delete_allowed_folder", kind="action")
def test_an_empty_folder_goes_and_the_answer_says_it():
    directory = _workdir()
    empty = os.path.join(directory, "пусто")
    os.mkdir(empty)
    result = _delete(empty)
    if result.is_error:
        error = assert_error(result, "consent not granted")
        assert os.path.isdir(empty), "a refused deletion removed the folder"
        assert_no_diff("a refused deletion must not touch the project")
        return
    assert_ok(result, "delete_allowed_folder")
    assert_contains(result.text or "", "Deleted the folder", "the answer says what happened")
    assert not os.path.exists(empty), "the granted deletion left the folder"
    assert os.path.isdir(directory), "the caller's own scratch root stays"
    _assert_no_folder_leaked(result, "an empty folder delete")
    assert_no_diff("a root-folder delete must not touch the project")


@e2e_test(tool="delete_allowed_folder", kind="action")
def test_a_non_empty_folder_is_refused_and_its_count_is_named():
    directory = _workdir()
    tree = os.path.join(directory, "обмен")
    os.mkdir(tree)
    _seed_tree(tree)
    refused = _delete(tree)
    error = assert_error(refused, "a non-empty folder without the flag")
    assert_contains(error, "recursive=true", "the refusal names the way through")
    assert_contains(error, "3 file(s)", "the refusal counts the files it found")
    assert_contains(error, "2 folder(s)", "and the folders below")
    assert_contains(error, "nothing was deleted", "and says nothing happened")
    assert len(_walk_files(tree)) == 3, "the refused call changed the tree"
    assert_no_diff("a refused folder delete must not touch the project")


@e2e_test(tool="delete_allowed_folder", kind="action")
def test_a_granted_recursive_delete_removes_that_tree_only():
    directory = _workdir()
    victim = os.path.join(directory, "обмен")
    os.mkdir(victim)
    _seed_tree(victim)
    sibling = os.path.join(directory, "осталось.md")
    with open(sibling, "w", encoding="utf-8", newline="") as handle:
        handle.write("текст")
    result = _delete(victim, recursive=True)
    if result.is_error:
        # A windowed stand where nobody answered the dialog: the tree must be whole.
        assert_error(result, "consent not granted")
        assert len(_walk_files(victim)) == 3, "a refused recursive delete changed the tree"
        assert os.path.isfile(sibling), "a refused delete took a file outside its path"
        assert_no_diff("a refused recursive delete must not touch the project")
        return
    assert_ok(result, "a granted recursive delete")
    assert not os.path.exists(victim), "the folder survived a granted delete"
    assert os.path.isfile(sibling), "the delete reached outside the addressed folder"
    assert os.path.isdir(directory), "the scratch directory itself stays"
    assert_no_diff("a granted folder delete must not touch the project")


@e2e_test(tool="delete_allowed_folder", kind="action")
def test_an_allowed_root_is_never_a_target():
    for name, folder in allowed_roots():
        for label, arguments in (("a plain call", {"path": name}),
                                 ("recursive", {"path": name, "recursive": True})):
            refused = call("delete_allowed_folder", arguments)
            error = assert_error(refused, "deleting the root with " + label)
            assert_contains(error, "Allowed root itself", "the guard says what it protects")
            assert_contains(error, "Nothing was deleted", "and that nothing went")
            assert os.path.isdir(folder), "the guard let the root be touched"
    assert_no_diff("the root guard must not touch the project")


@e2e_test(tool="delete_allowed_folder", kind="action")
def test_a_folder_holding_an_edt_project_is_refused_toward_its_own_tool():
    directory = _workdir()
    project = os.path.join(directory, "МояКонфигурация")
    os.makedirs(os.path.join(project, "DT-INF"), exist_ok=True)
    with open(os.path.join(project, ".project"), "w", encoding="utf-8", newline="") as handle:
        handle.write("description\n")
    with open(os.path.join(project, "DT-INF", "PROJECT.PMF"), "w", encoding="utf-8",
              newline="") as handle:
        handle.write("<x/>\n")
    refused = _delete(project, recursive=True)
    error = assert_error(refused, "a project folder")
    assert_contains(error, "delete_project", "the refusal sends the caller to the tool that knows")
    assert_contains(error, "project descriptor", "and says what it recognised")
    assert_error_quality(error, ctx="a project folder")
    assert os.path.isfile(os.path.join(project, ".project")), "the guard still deleted something"
    assert_no_diff("a refused project delete must not touch the project")


@e2e_test(tool="delete_allowed_folder", kind="action")
def test_a_location_outside_a_root_is_refused_without_touching_anything():
    first_root = allowed_roots()[0][0]
    for label, value in (
        ("absolute", tempfile.gettempdir()),
        ("escaping", first_root + "/../edt-e2e-outside"),
        ("unknown root", "e2e-no-such-root/inner"),
    ):
        refused = call("delete_allowed_folder", {"path": value, "recursive": True})
        error = assert_error(refused, "delete by an " + label + " path")
        assert_contains(error, "path", "the refusal names its parameter")
        assert_not_contains(error, "Deleted the folder", "an out-of-root call never reports a delete")
        _assert_no_folder_leaked(refused, label)
    assert os.path.isdir(tempfile.gettempdir()), "an absolute path deleted the temp root"
    assert_no_diff("a refused location must not touch the project")
