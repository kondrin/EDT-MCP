// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 DitriX
package com.ditrix.edt.mcp.server.tools.impl;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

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
 * Headless tests for {@link CreateAllowedFolderTool}: a created chain, an already existing folder,
 * the file that blocks a path, and the rule that nothing outside a root is created.
 */
public class CreateAllowedFolderToolTest
{
    @ClassRule
    public static final AllowedRootsFixture ROOTS = new AllowedRootsFixture();

    private final CreateAllowedFolderTool tool = new CreateAllowedFolderTool();
    private Path folder;

    @Before
    public void setUp() throws Exception
    {
        folder = Files.createTempDirectory("create-allowed-folder");
    }

    @After
    public void tearDown() throws Exception
    {
        deleteTree(folder);
    }

    static void deleteTree(Path root) throws Exception
    {
        if (!Files.exists(root))
        {
            return;
        }
        try (var walk = Files.walk(root))
        {
            walk.sorted(java.util.Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
        }
    }

    private String create(String relative)
    {
        Map<String, String> params = new HashMap<>();
        params.put("path", relative == null ? "" : AllowedRootsFixture.rooted(folder.resolve(relative)));
        return tool.execute(params);
    }

    @Test
    public void createsAFolderAndNamesItAsARootLocation()
    {
        String answer = create("Подсистема");
        assertFalse(answer, ToolResult.isErrorPayload(answer));
        assertTrue(answer, answer.contains("Created folders"));
        assertTrue(answer, answer.contains("Подсистема"));
        assertTrue(Files.isDirectory(folder.resolve("Подсистема")));
        assertFalse("the machine path stays here: " + answer, answer.contains(folder.toString()));
    }

    @Test
    public void createsEveryMissingLevelAndListsThemOutermostFirst()
    {
        String answer = create("Обмен/Вход/Архив");
        assertFalse(answer, ToolResult.isErrorPayload(answer));
        assertTrue(answer, answer.indexOf("Обмен") < answer.indexOf("Вход"));
        assertTrue(answer, answer.indexOf("Вход") < answer.indexOf("Архив"));
        assertTrue(Files.isDirectory(folder.resolve("Обмен").resolve("Вход").resolve("Архив")));
    }

    @Test
    public void anExistingFolderIsNotAnErrorAndChangesNothing() throws Exception
    {
        Files.createDirectories(folder.resolve("План"));
        long before = Files.getLastModifiedTime(folder.resolve("План")).toMillis();
        String answer = create("План");
        assertFalse(answer, ToolResult.isErrorPayload(answer));
        assertTrue(answer, answer.contains("already exists"));
        assertTrue("no second call may touch the folder",
            Files.getLastModifiedTime(folder.resolve("План")).toMillis() == before);
    }

    @Test
    public void aFileInTheWayIsRefusedAndLeftAlone() throws Exception
    {
        Files.writeString(folder.resolve("занято.md"), "x");
        String answer = create("занято.md/подпапка");
        assertTrue(answer, ToolResult.isErrorPayload(answer));
        org.junit.Assert.assertEquals("x", Files.readString(folder.resolve("занято.md")));
        assertFalse(Files.exists(folder.resolve("занято.md").resolve("подпапка")));
    }

    @Test
    public void refusesToCreateOutsideARootOrWithoutAPath()
    {
        Map<String, String> absolute = new HashMap<>();
        absolute.put("path", "/etc/e2e-mcp-test");
        assertTrue(ToolResult.isErrorPayload(tool.execute(absolute)));
        assertTrue(ToolResult.isErrorPayload(create(null)));
        Map<String, String> unknownRoot = new HashMap<>();
        unknownRoot.put("path", "e2e-no-such-root/x");
        assertTrue(ToolResult.isErrorPayload(tool.execute(unknownRoot)));
        assertFalse(Files.exists(Path.of("/etc/e2e-mcp-test")));
    }
}
