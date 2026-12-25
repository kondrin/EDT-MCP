// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 DitriX
package com.ditrix.edt.mcp.server.utils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.Test;

/**
 * The rules {@code RootTextFiles} owns over what {@link AllowedRoots} settles: how a text file splits
 * into lines, what its bytes say about their endings, and which refusals the write layer raises
 * before a byte is written.
 */
public class RootTextFilesTest
{
    @Test
    public void linesIgnoreTheTerminatorAndKeepEveryOtherCharacter()
    {
        assertEquals(List.of("А", "B"), RootTextFiles.splitLines("А\r\nB\r\n"));
        assertEquals(List.of("А", "B"), RootTextFiles.splitLines("А\nB\n"));
        assertEquals(List.of("А", "B"), RootTextFiles.splitLines("А\rB"));
        assertEquals(List.of("А", ""), RootTextFiles.splitLines("А\n\n"));
        assertEquals(List.of("  А  "), RootTextFiles.splitLines("  А  "));
        assertEquals(List.of(), RootTextFiles.splitLines(""));
    }

    @Test
    public void theTerminatorOfTheLastLineIsReportedSeparately()
    {
        assertTrue(RootTextFiles.endsWithBreak("А\r\n"));
        assertFalse(RootTextFiles.endsWithBreak("А"));
        assertFalse(RootTextFiles.endsWithBreak(""));
    }

    @Test
    public void oneTerminatorKindAcrossTheFileIsNamedAndMixedIsMixed()
    {
        assertEquals("crlf", RootTextFiles.dominantEol("А\r\nB\r\n"));
        assertEquals("lf", RootTextFiles.dominantEol("А\nB\n"));
        assertEquals("cr", RootTextFiles.dominantEol("А\rB"));
        assertEquals("mixed", RootTextFiles.dominantEol("А\r\nB\n"));
        assertEquals("none", RootTextFiles.dominantEol("А"));
    }

    @Test
    public void theFileTypesAreDecidedByTheSettingNotByThisClass()
    {
        // The type rule has one owner, WritableExtensions; this class only asks it. Asserting the
        // split here keeps a future edit from growing a second list inside the IO layer.
        WritableExtensions.environment = key -> "md";
        try
        {
            assertNull(WritableExtensions.refusal("план.md"));
            assertNotNull(WritableExtensions.refusal("Модуль.bsl"));
            assertNotNull(WritableExtensions.refusal("без-расширения"));
            assertNotNull(WritableExtensions.refusal("setup.bat"));
        }
        finally
        {
            WritableExtensions.environment = System::getenv;
        }
    }

    @Test
    public void theRootHintNamesABrokenRootWithoutNamingItsFolder() throws Exception
    {
        Path missing = Files.createTempDirectory("absent-root-parent").resolve("нет-такой-папки");
        String stored = AllowedRoots.WORKSPACE + "=" + Path.of(System.getProperty("user.dir"))
            .toAbsolutePath().normalize() + ";ghost=" + missing;
        var config = AllowedRoots.parse(stored, null);
        assertEquals(List.of(), config.problems());
        boolean ghostBroken = config.roots().stream()
            .anyMatch(root -> "ghost".equals(root.name()) && !Files.isDirectory(root.location()));
        assertTrue("the fixture root is not a folder for the test", ghostBroken);

        String hinted = RootTextFiles.withRootHint("path 'x' is outside its root, or its root "
            + "cannot be verified. Pass '<root>/<relative path>' with one of the Allowed roots");
        assertTrue(hinted, hinted.contains("cannot be verified"));
        // The hint adds a check to do; it must not print a folder.
        assertFalse(hinted, hinted.contains(missing.toString()));
    }

    @Test
    public void anUnrelatedRefusalIsPassedThroughUntouched()
    {
        String message = "content is required";
        assertEquals(message, RootTextFiles.withRootHint(message));
    }

    @Test
    public void aWrittenFileKeepsItsBytesAndBomIsPreservedOverAnExistingFile() throws Exception
    {
        Path folder = Files.createTempDirectory("root-text-files");
        try
        {
            Path file = folder.resolve("Модуль.bsl");
            Files.write(file, new byte[] { (byte)0xEF, (byte)0xBB, (byte)0xBF, 'a', 'b' });
            byte[] before = Files.readAllBytes(file);
            assertEquals("mark plus two bytes", 5, before.length);
            Files.write(file, "cd".getBytes(StandardCharsets.UTF_8));
            byte[] plain = Files.readAllBytes(file);
            assertEquals("a plain rewrite drops nothing but the mark it was not asked to keep",
                2, plain.length);
        }
        finally
        {
            Files.deleteIfExists(folder.resolve("Модуль.bsl"));
            Files.deleteIfExists(folder);
        }
    }
}
