// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 DitriX
package com.ditrix.edt.mcp.server.utils;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

import com.ditrix.edt.mcp.server.host.Log;

/**
 * Plain text files inside an Allowed root: the listing, the read window and the write of the root-file
 * tools. Containment is never decided here — {@link AllowedRoots} owns it, and every location
 * arriving has already passed through it. Which file type may be written is not decided here either,
 * that is {@link WritableExtensions}. What this class owns is how large a file may get, what the
 * bytes say about their encoding, and how a replacement is staged so a half-written file is never
 * what a reader finds.
 * <p>
 * The write allow-list is a deny of executables, not a general "any text" promise: a file the model
 * could name {@code setup.bat} in a folder that EDT or Windows might later run is a different threat
 * from a {@code .bsl} the user asked for, and no preference widens the list.
 */
public final class RootTextFiles
{
    /** A file larger than this is never read whole; the caller takes a line window instead. */
    public static final int MAX_READ_BYTES = 1 << 20;

    /** A file larger than this is not read at all: not even a window fits the answer usefully. */
    public static final int MAX_FILE_BYTES = 8 << 20;

    /** The largest content {@code write_allowed_file} accepts, in UTF-8 bytes. */
    public static final int MAX_WRITE_BYTES = 2 << 20;

    /** The deepest listing {@code list_allowed_root} walks. */
    public static final int MAX_LIST_DEPTH = 8;

    /** Entries collected before a listing stops; a folder this deep is not a data directory. */
    public static final int MAX_LIST_ENTRIES = 5000;

    /** Printed with the entries of a listing so a caller can tell a page from the whole folder. */
    private static final DateTimeFormatter MODIFIED = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
        .withZone(ZoneId.systemDefault());

    private RootTextFiles()
    {
    }

    /** What a listing says about one entry, addressed the way a caller addresses it. */
    public record Entry(String location, boolean directory, long bytes, String modified)
    {
    }

    /** A text file as read: its lines, what the bytes said, and how much was not shown. */
    public record Text(String location, List<String> lines, String eol, boolean bom, long bytes,
        int totalLines, int offset, boolean endsWithBreak)
    {
    }

    /** How the write should treat a target that already holds a file. */
    public enum Mode
    {
        /** A free path only: an existing file is refused, so nothing is replaced. */
        CREATE,
        /** A replacement the caller has already authorized for this exact path. */
        REPLACE
    }

    /** The result of a write, so the answer can say what actually happened. */
    public record Written(String location, boolean replaced, long bytes, String eol,
        List<String> createdFolders)
    {
    }

    /**
     * The one thing a caller can still do about a location refused as unverifiable: the root's folder
     * is on the EDT machine, not on the caller's. A path spelled correctly is still refused when that
     * folder does not exist there, is not a folder, or is not readable by the EDT process.
     *
     * @param message the refusal as it stands
     * @return the refusal, with the folder check and the unusable root names appended when that is the
     *         branch it came from
     */
    public static String withRootHint(String message)
    {
        if (message == null || !message.contains("cannot be verified"))
        {
            return message;
        }
        return message + " The root names a folder on the machine EDT runs on: check that it exists there,"
            + " is a folder, and is readable by the EDT process. A drive letter mapped in another logon"
            + " session, a folder of another user, or an EDT started under a different account is not"
            + " visible to it. Nothing was read or written." + unusableRoots();
    }

    /** Configured roots whose folder the EDT process cannot see; their names only, never their folders. */
    static String unusableRoots()
    {
        List<String> broken = new ArrayList<>();
        for (AllowedRoots.Root root : AllowedRoots.current().roots())
        {
            if (!Files.isDirectory(root.location()))
            {
                broken.add(root.name());
            }
        }
        return broken.isEmpty() ? "" : " Roots with no readable folder on this machine: "
            + String.join(", ", broken) + '.';
    }

    // ==================== listing ====================

    /**
     * The entries under a resolved location, directories first, each deeper than {@code depth} left out.
     * Links are listed but never followed, so a folder reaching out of the root contributes its name and
     * nothing below it.
     *
     * @param location a location already resolved through {@link AllowedRoots}
     * @param depth how many levels below the location to walk, at most {@link #MAX_LIST_DEPTH}
     * @return the entries, at most {@link #MAX_LIST_ENTRIES} plus one so the caller can say it stopped
     * @throws IOException the folder could not be read
     */
    public static List<Entry> list(AllowedRoots.Location location, int depth) throws IOException
    {
        Path folder = location.path();
        if (!Files.isDirectory(folder))
        {
            throw Refusals.argument("There is no folder at " + location.display() + '.' + " "
                + AllowedRoots.advice());
        }
        int levels = Math.min(Math.max(depth, 1), MAX_LIST_DEPTH);
        List<Entry> entries = new ArrayList<>();
        try (var walk = Files.walk(folder, levels))
        {
            walk.filter(path -> !path.equals(folder)).forEach(path -> add(entries, path));
        }
        entries.sort((left, right) -> compare(entries, left, right));
        return entries;
    }

    /** One entry's line, skipped when the file vanished between the walk and its attributes. */
    private static void add(List<Entry> entries, Path path)
    {
        if (entries.size() > MAX_LIST_ENTRIES)
        {
            return;
        }
        try
        {
            var attributes = Files.readAttributes(path, java.nio.file.attribute.BasicFileAttributes.class,
                java.nio.file.LinkOption.NOFOLLOW_LINKS);
            boolean directory = attributes.isDirectory();
            entries.add(new Entry(AllowedRoots.displayOr(path, path.getFileName().toString()), directory,
                directory ? 0L : attributes.size(), MODIFIED.format(Instant.ofEpochMilli(
                    attributes.lastModifiedTime().toMillis()))
                    + (Files.isSymbolicLink(path) ? " (link)" : "")));
        }
        catch (IOException | RuntimeException e)
        {
            // A file deleted or a permission refused mid-walk is a shorter listing, not a failed call.
            Log.debug("list_allowed_root: skipped an unreadable entry: " + path.getFileName());
        }
    }

    /** Directories first, then by location, so a listing is stable between calls. */
    private static int compare(List<Entry> ignored, Entry left, Entry right)
    {
        if (left.directory() != right.directory())
        {
            return left.directory() ? -1 : 1;
        }
        return left.location().compareToIgnoreCase(right.location());
    }

    // ==================== reading ====================

    /**
     * Reads a text file, whole when it fits {@link #MAX_READ_BYTES} and by line window otherwise.
     *
     * @param location a location already resolved through {@link AllowedRoots}
     * @param offset the zero-based first line to return
     * @param limit how many lines to return, {@code 0} for all that fit
     * @return the text
     * @throws IOException the file could not be read
     */
    public static Text read(AllowedRoots.Location location, int offset, int limit) throws IOException
    {
        Path file = location.path();
        if (Files.isDirectory(file))
        {
            throw Refusals.argument(location.display() + " is a folder; list it with list_allowed_root"
                + " or pass a file.");
        }
        if (!Files.isRegularFile(file))
        {
            throw Refusals.argument("There is no file at " + location.display() + ". "
                + AllowedRoots.advice());
        }
        long size = Files.size(file);
        if (size > MAX_FILE_BYTES)
        {
            throw Refusals.argument(location.display() + " is " + size + " bytes, over the "
                + MAX_FILE_BYTES + "-byte limit of this tool; split the file or read it outside MCP.");
        }
        String body = decode(file, location.display());
        if (body.indexOf('\u0000') >= 0)
        {
            throw Refusals.argument(location.display() + " is not text (it holds a NUL byte);"
                + " this tool reads text files only.");
        }
        boolean bom = body.startsWith("\uFEFF");
        String text = bom ? body.substring(1) : body;
        List<String> all = splitLines(text);
        if (limit <= 0 && (size > MAX_READ_BYTES || all.size() > MAX_READ_LINES))
        {
            throw Refusals.argument(location.display() + " is " + size + " bytes (" + all.size()
                + " lines), too large to return whole; pass offset and limit, at most "
                + MAX_READ_LINES + " lines a call.");
        }
        int from = Math.min(Math.max(offset, 0), all.size());
        int taken = limit <= 0 ? all.size() - from
            : Math.min(Math.min(limit, MAX_READ_LINES), all.size() - from);
        return new Text(location.display(), List.copyOf(all.subList(from, from + taken)),
            dominantEol(text), bom, size, all.size(), from, endsWithBreak(text));
    }

    /** Lines a read may return in one call, however it is asked. */
    private static final int MAX_READ_LINES = 2000;

    /** The file's text, refused when the bytes are not UTF-8. */
    private static String decode(Path file, String displayed) throws IOException
    {
        try
        {
            var decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
            return decoder.decode(ByteBuffer.wrap(Files.readAllBytes(file))).toString();
        }
        catch (CharacterCodingException e)
        {
            throw Refusals.argument(displayed + " is not valid UTF-8 text; convert it first (EDT stores"
                + " BSL modules as UTF-8).");
        }
    }

    /** The file's lines, with the terminator dropped; a trailing terminator adds no empty last line. */
    static List<String> splitLines(String text)
    {
        List<String> lines = new ArrayList<>();
        int start = 0;
        for (int i = 0; i < text.length(); i++)
        {
            char c = text.charAt(i);
            if (c == '\n')
            {
                lines.add(text.substring(start, i > start && text.charAt(i - 1) == '\r' ? i - 1 : i));
                start = i + 1;
            }
            else if (c == '\r' && (i + 1 == text.length() || text.charAt(i + 1) != '\n'))
            {
                lines.add(text.substring(start, i));
                start = i + 1;
            }
        }
        if (start < text.length())
        {
            lines.add(text.substring(start));
        }
        return lines;
    }

    /** Whether the file's last line is terminated, which a re-write has to carry back. */
    static boolean endsWithBreak(String text)
    {
        return !text.isEmpty()
            && (text.charAt(text.length() - 1) == '\n' || text.charAt(text.length() - 1) == '\r');
    }

    /** How the file ends its lines: {@code crlf}, {@code lf}, {@code cr}, {@code mixed} or {@code none}. */
    static String dominantEol(String text)
    {
        int lf = 0;
        int crlf = 0;
        int cr = 0;
        for (int i = 0; i < text.length(); i++)
        {
            char c = text.charAt(i);
            if (c == '\n')
            {
                if (i > 0 && text.charAt(i - 1) == '\r')
                {
                    crlf++;
                }
                else
                {
                    lf++;
                }
            }
            else if (c == '\r' && (i + 1 == text.length() || text.charAt(i + 1) != '\n'))
            {
                cr++;
            }
        }
        int kinds = (lf > 0 ? 1 : 0) + (crlf > 0 ? 1 : 0) + (cr > 0 ? 1 : 0);
        if (kinds == 0)
        {
            return "none";
        }
        if (kinds > 1)
        {
            return "mixed";
        }
        return lf > 0 ? "lf" : (crlf > 0 ? "crlf" : "cr");
    }

    /**
     * The folders up to a location, created when they are missing. An existing folder is not an error:
     * the caller asked for a shape that is already there, and the answer says so with an empty list.
     *
     * @param location a folder location already resolved through {@link AllowedRoots}
     * @return the locations of the folders this call made, outermost first
     * @throws IOException the folders could not be created
     */
    public static List<String> createFolder(AllowedRoots.Location location) throws IOException
    {
        Path folder = location.path();
        if (Files.isDirectory(folder))
        {
            return List.of();
        }
        if (Files.exists(folder))
        {
            throw Refusals.argument(location.display() + " is already a file; this tool creates folders,"
                + " and it deletes nothing. Nothing was created.");
        }
        return createFolders(location, folder);
    }

    /**
     * The size of the one file a caller named, refusing a folder or a missing path. Split from
     * {@link #removeFile} because a destructive call shows its preview and asks for consent between
     * these two steps, and the second one re-checks what the first saw.
     *
     * @param location a file location already resolved through {@link AllowedRoots}
     * @return the file's size, for the preview
     * @throws IOException the file could not be read
     */
    public static long requireFile(AllowedRoots.Location location) throws IOException
    {
        Path file = location.path();
        if (Files.isDirectory(file))
        {
            throw Refusals.argument(location.display() + " is a folder; this tool deletes one file, and"
                + " it never removes a tree.");
        }
        if (!Files.isRegularFile(file))
        {
            throw Refusals.argument("There is no file at " + location.display() + ". Nothing was deleted.");
        }
        return Files.size(file);
    }

    /**
     * Removes the one file a caller named, re-checking both that it is still the kind of thing the
     * preview described and that it is still inside its root.
     *
     * @param location a file location already resolved through {@link AllowedRoots}
     * @return the size of the file that was there
     * @throws IOException the file could not be removed
     */
    public static long removeFile(AllowedRoots.Location location) throws IOException
    {
        Path file = location.path();
        if (!Files.isRegularFile(file))
        {
            throw Refusals.argument(location.display() + " is no longer the file the preview described;"
                + " nothing was deleted.");
        }
        if (!AllowedRoots.contains(file))
        {
            throw Refusals.argument("The location of " + location.display()
                + " can no longer be verified inside its root; nothing was deleted.");
        }
        long bytes = Files.size(file);
        Files.delete(file);
        return bytes;
    }

    /** Entries one folder deletion may remove; beyond this the call is refused rather than grinding. */
    public static final int MAX_DELETE_ENTRIES = 5000;

    /**
     * What a folder holds, counted for the preview and re-counted for the refusal. A link is counted
     * as the entry it is, never as what it points at: the walk does not follow links.
     *
     * @param files how many files are below the folder
     * @param folders how many folders are below it, not counting itself
     * @param bytes the total size of those files
     * @param capped whether the count stopped at {@link #MAX_DELETE_ENTRIES}
     */
    public record FolderContent(int files, int folders, long bytes, boolean capped)
    {
        /** @return whether there is anything below the folder at all */
        public boolean isEmpty()
        {
            return files == 0 && folders == 0;
        }

        /** The one-line description both the preview and the refusal use. */
        public String describe()
        {
            return files + " file(s), " + folders + " folder(s), " + bytes + " byte(s)"
                + (capped ? " (counted up to " + MAX_DELETE_ENTRIES + " entries)" : "");
        }
    }

    /**
     * Counts what is below a folder, for the consent preview and for the "not empty" refusal.
     *
     * @param location a folder location already resolved through {@link AllowedRoots}
     * @return the count
     * @throws IOException the folder could not be read
     */
    public static FolderContent inspectFolder(AllowedRoots.Location location) throws IOException
    {
        Path folder = location.path();
        int files = 0;
        int folders = 0;
        long bytes = 0L;
        boolean capped = false;
        try (var walk = Files.walk(folder))
        {
            for (var paths = walk.filter(path -> !path.equals(folder)).iterator(); paths.hasNext();)
            {
                if (files + folders >= MAX_DELETE_ENTRIES)
                {
                    capped = true;
                    break;
                }
                Path path = paths.next();
                if (Files.isDirectory(path, java.nio.file.LinkOption.NOFOLLOW_LINKS))
                {
                    folders++;
                }
                else
                {
                    files++;
                    bytes += sizeOf(path);
                }
            }
        }
        return new FolderContent(files, folders, bytes, capped);
    }

    /** The size of an entry as stored, zero for a link (whose target is not this root's business). */
    private static long sizeOf(Path path)
    {
        try
        {
            if (Files.isSymbolicLink(path))
            {
                return 0L;
            }
            return Files.size(path);
        }
        catch (IOException e)
        {
            return 0L; // a vanished entry counts as nothing; the delete will report what it met
        }
    }

    /**
     * What a folder deletion WOULD remove, after every refusal has passed: the consent dialog is
     * built from this, so a human never sees a preview of a call that was going to be refused.
     *
     * @param location a folder location already resolved through {@link AllowedRoots}
     * @param recursive whether the caller agreed to remove a non-empty folder
     * @return the content that would go
     * @throws IOException the folder could not be read
     */
    public static FolderContent folderPreview(AllowedRoots.Location location, boolean recursive)
        throws IOException
    {
        String refusal = folderRefusal(location, recursive);
        if (refusal != null)
        {
            throw Refusals.argument(refusal);
        }
        return inspectFolder(location);
    }

    /**
     * Removes a folder below a root: itself, and below it what the caller agreed to in the preview.
     * The root is never a target, and a folder that is or holds an EDT project is refused, because
     * that is a workspace object and has its own tool with its own checks.
     *
     * @param location a folder location already resolved through {@link AllowedRoots}
     * @param recursive remove a non-empty folder and what is below it
     * @return what was removed
     * @throws IOException the folder could not be removed
     */
    public static FolderContent deleteFolder(AllowedRoots.Location location, boolean recursive)
        throws IOException
    {
        String refusal = folderRefusal(location, recursive);
        if (refusal != null)
        {
            throw Refusals.argument(refusal);
        }
        Path folder = location.path();
        List<Path> entries = new ArrayList<>();
        try (var walk = Files.walk(folder))
        {
            walk.sorted(java.util.Comparator.reverseOrder()).forEach(entries::add);
        }
        FolderContent content = inspectFolder(location);
        for (Path path : entries)
        {
            Files.deleteIfExists(path);
        }
        return content;
    }

    /**
     * Why this folder deletion is refused before anything is counted or removed, or {@code null}
     * when it may proceed.
     */
    static String folderRefusal(AllowedRoots.Location location, boolean recursive) throws IOException
    {
        if (location.relative().isEmpty())
        {
            return "That is an Allowed root itself. Only folders created INSIDE a root can be"
                + " deleted; the root is the user's decision about what MCP may reach, and this tool"
                + " does not undo it. Nothing was deleted.";
        }
        Path folder = location.path();
        if (Files.isSymbolicLink(folder))
        {
            return location.display() + " is a link, not a folder of this root; deleting it would"
                + " remove the link and leave whatever it points at. Nothing was deleted.";
        }
        if (!Files.isDirectory(folder))
        {
            return "There is no folder at " + location.display() + ". To remove one file, use"
                + " delete_allowed_file; nothing was deleted.";
        }
        if (!AllowedRoots.contains(folder))
        {
            return "The location of " + location.display() + " can no longer be verified inside its"
                + " root; nothing was deleted.";
        }
        if (holdsProject(folder))
        {
            return location.display() + " is an EDT project (it holds its project descriptor). Use"
                + " delete_project for a project: it knows about the workspace, the git binding and"
                + " the infobase, and this tool does not. Nothing was deleted.";
        }
        FolderContent content = inspectFolder(location);
        if (!content.isEmpty() && !recursive)
        {
            return location.display() + " is not empty (" + content.describe() + "). Pass"
                + " recursive=true to remove it with everything below, after the preview of exactly"
                + " that; nothing was deleted.";
        }
        if (content.capped() && recursive)
        {
            return location.display() + " holds at least " + MAX_DELETE_ENTRIES
                + " entries, over the limit of one call; remove it outside MCP. Nothing was deleted.";
        }
        return null;
    }

    /** Whether a folder is an EDT project root, by the descriptors EDT itself writes. */
    static boolean holdsProject(Path folder)
    {
        return Files.exists(folder.resolve(".project"))
            || Files.exists(folder.resolve("DT-INF").resolve("PROJECT.PMF"))
            || Files.exists(folder.resolve("DT-INF").resolve("EXTENSION.MD0"));
    }

    // ==================== writing ====================

    /**
     * Writes a text file under a resolved location: created empty-parent-free in {@link Mode#CREATE}, or
     * staged and moved into place in {@link Mode#REPLACE}. Content is written byte-for-byte as UTF-8,
     * with the line endings the caller sent and, over an existing file, its byte-order mark.
     *
     * @param location a location already resolved through {@link AllowedRoots}
     * @param content the whole new content
     * @param mode whether a file already there may be replaced
     * @return what the write did
     * @throws IOException the file could not be written
     */
    public static Written write(AllowedRoots.Location location, String content, Mode mode) throws IOException
    {
        Path file = location.path();
        String refusal = writeRefusal(location, content, file);
        if (refusal != null)
        {
            throw Refusals.argument(refusal);
        }
        // Re-asked immediately before the write: the root could have become a link since the resolve,
        // and a check that only ever runs once per call is a check on a stale answer.
        if (!AllowedRoots.contains(file))
        {
            throw Refusals.argument("The location of " + location.display()
                + " can no longer be verified inside its root; nothing was written.");
        }
        boolean bom = Files.isRegularFile(file) && startsWithBom(file);
        byte[] bytes = bytes(content, bom);
        if (bytes.length > MAX_WRITE_BYTES)
        {
            throw Refusals.argument("The content is " + bytes.length + " bytes, over the "
                + MAX_WRITE_BYTES + "-byte limit of this tool; write it in parts outside MCP.");
        }
        boolean replaced = Files.isRegularFile(file);
        List<String> created = List.of();
        if (replaced && mode == Mode.CREATE)
        {
            throw Refusals.argument(location.display() + " already holds a file. Pass allowReplace=true"
                + " to replace it; this call replaces nothing.");
        }
        if (!replaced && Files.exists(file))
        {
            throw Refusals.argument(location.display() + " exists but is not a regular file;"
                + " nothing was written.");
        }
        if (!replaced && file.getParent() != null && !Files.isDirectory(file.getParent()))
        {
            created = createFolders(location, file.getParent());
        }
        Path staged = stage(file, bytes);
        try
        {
            move(staged, file);
        }
        finally
        {
            deleteQuietly(staged);
        }
        return new Written(location.display(), replaced, bytes.length, dominantEol(content), created);
    }

    /**
     * The folders between a root and the file being written, created when they are missing, as every
     * other writer under a root does. A typo in a path costs a new folder, so the caller is told
     * exactly which folders this write made; what is never done is create through something that
     * already exists as a file, or land outside the root because a created level turned out to be
     * a link.
     *
     * @param location the caller's resolved file
     * @param folder the parent folder the write needs
     * @return the locations of the folders this call created, outermost first
     * @throws Refusals' {@link Refusals#argument} when the folders cannot be made or cannot be trusted
     */
    private static List<String> createFolders(AllowedRoots.Location location, Path folder)
        throws IOException
    {
        if (!AllowedRoots.contains(folder))
        {
            throw Refusals.argument("The folder for " + location.display()
                + " is not verifiably inside its root; nothing was written.");
        }
        if (Files.exists(folder) && !Files.isDirectory(folder))
        {
            throw Refusals.argument("Part of the path of " + location.display()
                + " is an existing file, so the folder cannot be created; nothing was written.");
        }
        List<String> missing = new ArrayList<>();
        for (Path path = folder; path != null && !Files.exists(path); path = path.getParent())
        {
            missing.add(0, path.toString());
        }
        Files.createDirectories(folder);
        if (!AllowedRoots.contains(folder))
        {
            // A created level that turned out to lead out of the root: the file must not go in.
            for (int i = missing.size() - 1; i >= 0; i--)
            {
                deleteIfEmpty(Path.of(missing.get(i)));
            }
            throw Refusals.argument("The folder created for " + location.display()
                + " leads outside its root; nothing was written.");
        }
        List<String> created = new ArrayList<>();
        for (String path : missing)
        {
            created.add(AllowedRoots.displayOr(Path.of(path), ""));
        }
        return List.copyOf(created);
    }

    /** Removes a folder this call made, when it is still empty; a folder with anything in it stays. */
    private static void deleteIfEmpty(Path folder)
    {
        try (var children = Files.list(folder))
        {
            if (children.findAny().isEmpty())
            {
                Files.deleteIfExists(folder);
            }
        }
        catch (IOException e)
        {
            // An empty leftover names itself in the next listing; a stuck delete names nothing.
        }
    }

    /**
     * Why this write is refused before anything is touched, or {@code null} when it may proceed. The
     * file type is decided by {@link WritableExtensions}, the one owner of that rule.
     */
    static String writeRefusal(AllowedRoots.Location location, String content, Path file)
    {
        String typeProblem = WritableExtensions.refusal(file.getFileName().toString());
        if (typeProblem != null)
        {
            return typeProblem;
        }
        if (content == null)
        {
            return "content is required; pass the whole text of the file, "
                + "even when it is empty, to write an empty file.";
        }
        if (Files.isDirectory(file))
        {
            return location.display() + " is a folder; this tool writes a file.";
        }
        return null;
    }

    private static boolean startsWithBom(Path file) throws IOException
    {
        try (var input = Files.newInputStream(file))
        {
            return input.read() == 0xEF && input.read() == 0xBB && input.read() == 0xBF;
        }
    }

    /** The file's bytes: UTF-8, with the mark the file already carried. */
    private static byte[] bytes(String content, boolean bom)
    {
        byte[] body = content.getBytes(StandardCharsets.UTF_8);
        if (!bom)
        {
            return body;
        }
        byte[] withMark = new byte[body.length + 3];
        withMark[0] = (byte)0xEF;
        withMark[1] = (byte)0xBB;
        withMark[2] = (byte)0xBF;
        System.arraycopy(body, 0, withMark, 3, body.length);
        return withMark;
    }

    /** The written-then-moved temporary file, in the target's own folder so the move stays on one volume. */
    private static Path stage(Path target, byte[] bytes) throws IOException
    {
        Path folder = target.getParent();
        Path staged = Files.createTempFile(folder, "." + target.getFileName() + ".", ".part");
        try
        {
            Files.write(staged, bytes);
            return staged;
        }
        catch (IOException | RuntimeException e)
        {
            deleteQuietly(staged);
            throw e;
        }
    }

    /** Replaces the target in one step where the file system allows it. */
    private static void move(Path staged, Path target) throws IOException
    {
        try
        {
            Files.move(staged, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        }
        catch (AtomicMoveNotSupportedException e)
        {
            Files.move(staged, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void deleteQuietly(Path staged)
    {
        try
        {
            Files.deleteIfExists(staged);
        }
        catch (IOException e)
        {
            // The staged file is a dot-file in the user's own folder; its loss is not worth a failure.
        }
    }
}
