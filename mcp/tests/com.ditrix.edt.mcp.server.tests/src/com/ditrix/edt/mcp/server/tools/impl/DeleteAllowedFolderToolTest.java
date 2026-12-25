// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 DitriX
package com.ditrix.edt.mcp.server.tools.impl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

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
import com.ditrix.edt.mcp.server.utils.AllowedRoots;
import com.ditrix.edt.mcp.server.utils.AllowedRootsFixture;
import com.ditrix.edt.mcp.server.utils.DestructiveConsentGate.ConsentDecision;

/**
 * Headless tests for {@link DeleteAllowedFolderTool}: the empty folder, the recursive tree, the
 * two things it must never touch (a root and a project), and the consent verdicts around them.
 */
public class DeleteAllowedFolderToolTest
{
    @ClassRule
    public static final AllowedRootsFixture ROOTS = new AllowedRootsFixture();

    private Path folder;
    private final AtomicInteger asks = new AtomicInteger();

    @Before
    public void setUp() throws Exception
    {
        folder = Files.createTempDirectory("delete-allowed-folder");
        asks.set(0);
    }

    @After
    public void tearDown() throws Exception
    {
        CreateAllowedFolderToolTest.deleteTree(folder);
    }

    private String delete(String relative, boolean recursive, ConsentDecision verdict)
    {
        DeleteAllowedFolderTool tool = new DeleteAllowedFolderTool((name, preview) ->
        {
            asks.incrementAndGet();
            return verdict;
        });
        Map<String, String> params = new HashMap<>();
        if (relative != null)
        {
            params.put("path", AllowedRootsFixture.rooted(folder.resolve(relative)));
        }
        if (recursive)
        {
            params.put("recursive", "true");
        }
        return tool.execute(params);
    }

    /** A folder with two files in it and one below a child. */
    private void seedTree(String relative) throws Exception
    {
        Path root = folder.resolve(relative);
        Files.createDirectories(root.resolve("вложенный"));
        Files.writeString(root.resolve("один.txt"), "12345");
        Files.writeString(root.resolve("вложенный/два.txt"), "678");
    }

    @Test
    public void removesAnEmptyFolderAndSaysSo() throws Exception
    {
        Files.createDirectories(folder.resolve("пусто"));
        String answer = delete("пусто", false, ConsentDecision.ALLOW);
        assertFalse(answer, ToolResult.isErrorPayload(answer));
        assertTrue(answer, answer.contains("Deleted the folder"));
        assertFalse(Files.exists(folder.resolve("пусто")));
        assertEquals("one folder, one question", 1, asks.get());
        assertFalse("the machine path stays here: " + answer, answer.contains(folder.toString()));
    }

    @Test
    public void aNonEmptyFolderIsRefusedUntilTheCallSaysRecursive() throws Exception
    {
        seedTree("обмен");
        String answer = delete("обмен", false, ConsentDecision.ALLOW);
        assertTrue(answer, ToolResult.isErrorPayload(answer));
        assertTrue(answer, answer.contains("recursive=true"));
        assertTrue("the refusal counts what is there", answer.contains("2 file(s), 1 folder(s)"));
        assertEquals("a refusal before the preview must not open a dialog", 0, asks.get());
        assertTrue(Files.isRegularFile(folder.resolve("обмен").resolve("один.txt")));
    }

    @Test
    public void recursiveAllowedRemovesTheWholeTree() throws Exception
    {
        seedTree("обмен");
        String answer = delete("обмен", true, ConsentDecision.ALLOW);
        assertFalse(answer, ToolResult.isErrorPayload(answer));
        assertTrue(answer, answer.contains("2 file(s), 1 folder(s)"));
        assertFalse(Files.exists(folder.resolve("обмен")));
        assertEquals(1, asks.get());
    }

    @Test
    public void aRefusedConsentDeletesNothing() throws Exception
    {
        seedTree("нужное");
        String answer = delete("нужное", true, ConsentDecision.REJECT);
        assertTrue(answer, ToolResult.isErrorPayload(answer));
        assertTrue(answer, answer.contains("Nothing was deleted"));
        assertTrue(Files.isRegularFile(folder.resolve("нужное").resolve("вложенный").resolve("два.txt")));
        assertEquals(1, asks.get());
    }

    @Test
    public void aTimeoutIsItsOwnRefusalAndDeletesNothing() throws Exception
    {
        Files.createDirectories(folder.resolve("ждёт"));
        String answer = delete("ждёт", false, ConsentDecision.TIMEOUT);
        assertTrue(answer, ToolResult.isErrorPayload(answer));
        assertTrue(Files.isDirectory(folder.resolve("ждёт")));
    }

    @Test
    public void anAllowedRootItselfIsNeverATarget()
    {
        DeleteAllowedFolderTool tool = new DeleteAllowedFolderTool((name, preview) ->
        {
            asks.incrementAndGet();
            return ConsentDecision.ALLOW;
        });
        String answer = tool.execute(Map.of("path", AllowedRoots.WORKSPACE));
        assertTrue(answer, ToolResult.isErrorPayload(answer));
        assertTrue(answer, answer.contains("Allowed root itself"));
        assertEquals("the guard runs before the human is asked", 0, asks.get());

        String recursive = tool.execute(Map.of("path", AllowedRoots.WORKSPACE, "recursive", "true"));
        assertTrue(ToolResult.isErrorPayload(recursive));
        assertTrue(recursive, recursive.contains("Allowed root itself"));
        assertEquals(0, asks.get());
    }

    @Test
    public void aFolderHoldingAnEdtProjectIsRefusedTowardDeleteProject() throws Exception
    {
        Path project = folder.resolve("МояКонфигурация");
        Files.createDirectories(project.resolve("DT-INF"));
        Files.writeString(project.resolve(".project"), "description\n");
        Files.writeString(project.resolve("DT-INF").resolve("PROJECT.PMF"), "<x/>");
        String answer = delete("МояКонфигурация", true, ConsentDecision.ALLOW);
        assertTrue(answer, ToolResult.isErrorPayload(answer));
        assertTrue(answer, answer.contains("delete_project"));
        assertTrue("the project stays", Files.isRegularFile(project.resolve(".project")));
        assertEquals(0, asks.get());
    }

    @Test
    public void aMissingFolderAndAMissingPathAreRefusedWithoutAsking()
    {
        assertTrue(ToolResult.isErrorPayload(delete("нет-такого", false, ConsentDecision.ALLOW)));
        assertTrue(ToolResult.isErrorPayload(delete(null, false, ConsentDecision.ALLOW)));
        assertEquals(0, asks.get());
    }

    @Test
    public void theToolIsDeclaredDestructiveAndGated()
    {
        assertEquals("delete_allowed_folder", DeleteAllowedFolderTool.NAME);
        assertTrue("the consent gate must know it",
            com.ditrix.edt.mcp.server.utils.DestructiveConsentGate.GATED_TOOLS
                .contains(DeleteAllowedFolderTool.NAME));
        com.ditrix.edt.mcp.server.protocol.jsonrpc.ToolAnnotations hints =
            com.ditrix.edt.mcp.server.protocol.jsonrpc.ToolAnnotationClassifier
                .classify(DeleteAllowedFolderTool.NAME);
        assertEquals(Boolean.FALSE, hints.getReadOnlyHint());
        assertEquals(Boolean.TRUE, hints.getDestructiveHint());
    }
}
