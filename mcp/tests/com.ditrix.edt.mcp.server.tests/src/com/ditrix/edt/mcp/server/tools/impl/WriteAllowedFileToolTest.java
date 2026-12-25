// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 DitriX
package com.ditrix.edt.mcp.server.tools.impl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import org.junit.After;
import org.junit.Before;
import org.junit.ClassRule;
import org.junit.Test;

import com.ditrix.edt.mcp.server.protocol.ToolResult;
import com.ditrix.edt.mcp.server.utils.AllowedRootsFixture;

/**
 * Headless tests for {@link WriteAllowedFileTool}: a created file, a replacement only when it was
 * allowed, and the refusals that must leave the file system exactly as it was.
 */
public class WriteAllowedFileToolTest
{
    @ClassRule
    public static final AllowedRootsFixture ROOTS = new AllowedRootsFixture();

    /** The user's own list: a fresh stand writes nothing until the field is filled. */
    @ClassRule
    public static final org.junit.rules.ExternalResource WRITABLE =
        new com.ditrix.edt.mcp.server.utils.WritableExtensionsFixture("bsl, md, txt");

    private final WriteAllowedFileTool tool = new WriteAllowedFileTool();
    private Path folder;

    @Before
    public void setUp() throws Exception
    {
        folder = Files.createTempDirectory("write-allowed");
    }

    @After
    public void tearDown() throws Exception
    {
        try (var walk = Files.walk(folder))
        {
            walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        }
    }

    private String write(String relative, String content, String allowReplace)
    {
        Map<String, String> params = new HashMap<>();
        params.put("path", AllowedRootsFixture.rooted(folder.resolve(relative)));
        params.put("content", content);
        if (allowReplace != null)
        {
            params.put("allowReplace", allowReplace);
        }
        return tool.execute(params);
    }

    @Test
    public void createsAFileAndWritesTheTextAsGiven() throws Exception
    {
        String answer = write("МодульБСЛ.bsl", "Процедура А()\r\nКонецПроцедуры\r\n", null);
        assertFalse(answer, ToolResult.isErrorPayload(answer));
        assertTrue(answer, answer.contains("Created"));
        byte[] onDisk = Files.readAllBytes(folder.resolve("МодульБСЛ.bsl"));
        assertTrue(new String(onDisk, StandardCharsets.UTF_8).endsWith("КонецПроцедуры\r\n"));
        assertFalse("no byte-order mark was asked for", onDisk.length > 3
            && (onDisk[0] & 0xFF) == 0xEF);
    }

    @Test
    public void refusesToReplaceUntilTheCallSaysSo() throws Exception
    {
        write("notes.md", "first\n", null);
        String answer = write("notes.md", "second\n", null);
        assertTrue(answer, ToolResult.isErrorPayload(answer));
        assertTrue(answer, answer.contains("allowReplace"));
        assertTrue("the refused write left the file alone",
            Files.readString(folder.resolve("notes.md")).equals("first\n"));
        assertFalse(Files.exists(folder.resolve("notes.md.bak")));
    }

    @Test
    public void replacesWhenAllowedAndKeepsTheExistingByteOrderMark() throws Exception
    {
        Files.write(folder.resolve("module.bsl"), new byte[] { (byte)0xEF, (byte)0xBB, (byte)0xBF, 'o', 'l', 'd' });
        String answer = write("module.bsl", "new\n", "true");
        assertFalse(answer, ToolResult.isErrorPayload(answer));
        assertTrue(answer, answer.contains("Replaced"));
        byte[] onDisk = Files.readAllBytes(folder.resolve("module.bsl"));
        assertTrue((onDisk[0] & 0xFF) == 0xEF && (onDisk[1] & 0xFF) == 0xBB && (onDisk[2] & 0xFF) == 0xBF);
        assertTrue(new String(onDisk, 3, onDisk.length - 3, StandardCharsets.UTF_8).equals("new\n"));
    }

    @Test
    public void neverWritesAnExecutable() throws Exception
    {
        for (String name : new String[] { "setup.bat", "run.ps1", "tool.exe", "start.cmd", "no-extension" })
        {
            String answer = write(name, "echo hi\n", null);
            assertTrue(name, ToolResult.isErrorPayload(answer));
            assertTrue(name, answer.contains("nothing was written"));
            assertFalse(name, Files.exists(folder.resolve(name)));
        }
    }

    @Test
    public void writesIntoAFolderItCreatedAndNamesWhatItMade() throws Exception
    {
        String answer = write("Подсистема/Модуль.bsl", "Тест\n", null);
        assertFalse(answer, ToolResult.isErrorPayload(answer));
        assertTrue(answer, answer.contains("Created folders"));
        assertTrue(answer, answer.contains("Подсистема"));
        assertTrue(Files.isDirectory(folder.resolve("Подсистема")));
        assertTrue(Files.isRegularFile(folder.resolve("Подсистема").resolve("Модуль.bsl")));
    }

    @Test
    public void doesNotCreateAFolderThatAlreadyExistsAsAFile() throws Exception
    {
        Files.writeString(folder.resolve("занято.txt"), "x");
        String answer = write("занято.txt/внутри.bsl", "y\n", null);
        assertTrue(answer, ToolResult.isErrorPayload(answer));
        assertFalse(Files.exists(folder.resolve("занято.txt").resolve("внутри.bsl")));
        assertEquals("the file that blocked the path is untouched", "x",
            Files.readString(folder.resolve("занято.txt")));
    }

    @Test
    public void refusesContentOverTheLimitWithoutTouchingThePath() throws Exception
    {
        String answer = write("big.txt", "x".repeat((2 << 20) + 1), null);
        assertTrue(answer, ToolResult.isErrorPayload(answer));
        assertFalse(Files.exists(folder.resolve("big.txt")));
    }

    @Test
    public void refusesALocationOutsideItsRoot() throws Exception
    {
        Map<String, String> params = new HashMap<>();
        params.put("path", "/tmp/outside.bsl");
        params.put("content", "x");
        assertTrue(ToolResult.isErrorPayload(tool.execute(params)));
        params.put("path", "..\\escape.bsl");
        assertTrue(ToolResult.isErrorPayload(tool.execute(params)));
    }

    @Test
    public void anEmptyContentIsAWayToWriteAnEmptyFile() throws Exception
    {
        assertFalse(ToolResult.isErrorPayload(write("empty.txt", "", null)));
        assertEquals(0L, Files.size(folder.resolve("empty.txt")));
    }
}
