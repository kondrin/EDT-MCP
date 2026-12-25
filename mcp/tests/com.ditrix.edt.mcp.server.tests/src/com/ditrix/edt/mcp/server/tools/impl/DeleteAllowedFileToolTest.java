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
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.After;
import org.junit.Before;
import org.junit.ClassRule;
import org.junit.Test;

import com.ditrix.edt.mcp.server.protocol.ToolResult;
import com.ditrix.edt.mcp.server.utils.AllowedRootsFixture;
import com.ditrix.edt.mcp.server.utils.DestructiveConsentGate.ConsentDecision;

/**
 * Headless tests for {@link DeleteAllowedFileTool} through its consent seam: the verdict that lets
 * one file go, the verdicts that must not, and the refusals that must not even ask.
 */
public class DeleteAllowedFileToolTest
{
    @ClassRule
    public static final AllowedRootsFixture ROOTS = new AllowedRootsFixture();

    private Path folder;
    private final AtomicInteger asks = new AtomicInteger();

    @Before
    public void setUp() throws Exception
    {
        folder = Files.createTempDirectory("delete-allowed-file");
        asks.set(0);
    }

    @After
    public void tearDown() throws Exception
    {
        CreateAllowedFolderToolTest.deleteTree(folder);
    }

    private String delete(String relative, ConsentDecision verdict)
    {
        DeleteAllowedFileTool tool = new DeleteAllowedFileTool((name, preview) ->
        {
            asks.incrementAndGet();
            return verdict;
        });
        Map<String, String> params = new HashMap<>();
        params.put("path", relative == null ? "" : AllowedRootsFixture.rooted(folder.resolve(relative)));
        return tool.execute(params);
    }

    private Path seed(String name, String body) throws Exception
    {
        Path file = folder.resolve(name);
        Files.writeString(file, body, StandardCharsets.UTF_8);
        return file;
    }

    @Test
    public void anAllowedDeletionRemovesThatFileAndReportsItsSize() throws Exception
    {
        Path file = seed("Модуль.bsl", "Процедура Тест()\r\nКонецПроцедуры\r\n");
        int bytes = (int) Files.size(file);
        String answer = delete("Модуль.bsl", ConsentDecision.ALLOW);
        assertFalse(answer, ToolResult.isErrorPayload(answer));
        assertTrue(answer, answer.contains("Deleted " + bytes + " bytes"));
        assertFalse(Files.exists(file));
        assertEquals("one file, one question", 1, asks.get());
        assertFalse("the machine path stays here: " + answer, answer.contains(folder.toString()));
    }

    @Test
    public void aRefusedDeletionAsksOnceAndDeletesNothing() throws Exception
    {
        Path file = seed("нужное.md", "не трогать");
        String answer = delete("нужное.md", ConsentDecision.REJECT);
        assertTrue(answer, ToolResult.isErrorPayload(answer));
        assertTrue(answer, answer.toLowerCase().contains("declined")
            || answer.toLowerCase().contains("reject"));
        assertTrue(answer, answer.contains("Nothing was deleted"));
        assertTrue(answer, answer.contains("нужное.md"));
        assertEquals("не трогать", Files.readString(file));
        assertEquals(1, asks.get());
    }

    @Test
    public void aTimeoutIsItsOwnRefusalAndDeletesNothing() throws Exception
    {
        Path file = seed("ждёт.md", "x");
        String answer = delete("ждёт.md", ConsentDecision.TIMEOUT);
        assertTrue(answer, ToolResult.isErrorPayload(answer));
        assertTrue("a timeout must not read like a human's refusal",
            !answer.contains("rejected") || answer.toLowerCase().contains("timeout")
                || answer.toLowerCase().contains("wait"));
        assertEquals("x", Files.readString(file));
    }

    @Test
    public void nothingIsAskedForAFolderAMissingFileOrAnOutsidePath() throws Exception
    {
        Files.createDirectories(folder.resolve("папка"));
        assertTrue(ToolResult.isErrorPayload(delete("папка", ConsentDecision.ALLOW)));
        assertTrue(ToolResult.isErrorPayload(delete("нет-такого.txt", ConsentDecision.ALLOW)));
        assertTrue(ToolResult.isErrorPayload(delete(null, ConsentDecision.ALLOW)));
        assertEquals("a refusal before the preview must not open a dialog", 0, asks.get());
        assertTrue(Files.isDirectory(folder.resolve("папка")));
    }

    @Test
    public void aFileIsDeletedWhereASubfolderStillStands() throws Exception
    {
        Files.createDirectories(folder.resolve("Обмен"));
        seed("Обмен/файл.txt", "данные");
        assertFalse(ToolResult.isErrorPayload(delete("Обмен/файл.txt", ConsentDecision.ALLOW)));
        assertFalse(Files.exists(folder.resolve("Обмен").resolve("файл.txt")));
        assertTrue("deleting a file never takes its folder with it",
            Files.isDirectory(folder.resolve("Обмен")));
    }

    @Test
    public void theToolIsDeclaredDestructiveAndGated()
    {
        assertEquals("delete_allowed_file", DeleteAllowedFileTool.NAME);
        assertTrue("the consent gate must know it",
            com.ditrix.edt.mcp.server.utils.DestructiveConsentGate.GATED_TOOLS
                .contains(DeleteAllowedFileTool.NAME));
        com.ditrix.edt.mcp.server.protocol.jsonrpc.ToolAnnotations hints =
            com.ditrix.edt.mcp.server.protocol.jsonrpc.ToolAnnotationClassifier
                .classify(DeleteAllowedFileTool.NAME);
        assertEquals(Boolean.FALSE, hints.getReadOnlyHint());
        assertEquals("a client must see it can destroy content", Boolean.TRUE,
            hints.getDestructiveHint());
    }
}
