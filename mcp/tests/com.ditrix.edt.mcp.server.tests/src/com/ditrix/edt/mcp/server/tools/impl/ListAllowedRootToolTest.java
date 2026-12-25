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
 * Headless tests for {@link ListAllowedRootTool}: what a folder answers with, how deep and how
 *paged, and that an answer never prints the folder behind a root name.
 */
public class ListAllowedRootToolTest
{
    @ClassRule
    public static final AllowedRootsFixture ROOTS = new AllowedRootsFixture();

    private final ListAllowedRootTool tool = new ListAllowedRootTool();
    private Path folder;

    @Before
    public void setUp() throws Exception
    {
        folder = Files.createTempDirectory("list-allowed");
        Files.createDirectories(folder.resolve("Подкаталог"));
        Files.writeString(folder.resolve("Заметки.md"), "текст");
        Files.writeString(folder.resolve("Модуль.bsl"), "Процедура Тест()\r\nКонецПроцедуры\r\n");
        Files.writeString(folder.resolve("Подкаталог/Вложенный.bsl"), "Глубоко\n");
    }

    @After
    public void tearDown() throws Exception
    {
        try (var walk = Files.walk(folder))
        {
            walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        }
    }

    private String list(String... keysAndValues)
    {
        Map<String, String> params = new HashMap<>();
        for (int i = 0; i + 1 < keysAndValues.length; i += 2)
        {
            params.put(keysAndValues[i], keysAndValues[i + 1]);
        }
        return tool.execute(params);
    }

    private String rooted(String relative)
    {
        return AllowedRootsFixture.rooted(folder.resolve(relative));
    }

    @Test
    public void listsOneLevelByDefaultWithRootRelativeLocations()
    {
        String answer = list("path", rooted("."));
        assertFalse(answer, ToolResult.isErrorPayload(answer));
        assertTrue(answer, answer.contains("Модуль.bsl"));
        assertTrue(answer, answer.contains("Заметки.md"));
        assertTrue(answer, answer.contains("Подкаталог"));
        assertFalse("one level does not show a nested file: " + answer, answer.contains("Вложенный.bsl"));
        assertFalse("the folder itself stays on this machine: " + answer, answer.contains(folder.toString()));
    }

    @Test
    public void directoriesComeBeforeFilesInStableOrder()
    {
        String answer = list("path", rooted("."));
        assertTrue("the directory row precedes the files: " + answer,
            answer.indexOf("Подкаталог") < answer.indexOf("Заметки.md"));
    }

    @Test
    public void depthWalksDeeper()
    {
        String answer = list("path", rooted("."), "depth", "2");
        assertTrue(answer, answer.contains("Вложенный.bsl"));
    }

    @Test
    public void reportsTheSizeOfAFileAndNoneForAFolder() throws Exception
    {
        long bytes = Files.size(folder.resolve("Заметки.md"));
        String answer = list("path", rooted("."));
        assertTrue(answer, answer.contains(Long.toString(bytes)));
        assertTrue(answer, answer.contains("| dir |") || answer.contains("dir "));
    }

    @Test
    public void pagesTheListing()
    {
        String answer = list("path", rooted("."), "limit", "1");
        assertTrue(answer, answer.contains("offset=1"));
        String second = list("path", rooted("."), "limit", "1", "offset", "1");
        assertFalse("the second page differs from the first", second.equals(answer));
    }

    @Test
    public void withoutPathItNamesTheRootsAndNotTheirFolders()
    {
        String answer = list();
        assertFalse(answer, ToolResult.isErrorPayload(answer));
        assertTrue(answer, answer.contains("tmp"));
        assertFalse(answer, answer.contains(System.getProperty("java.io.tmpdir")));
    }

    @Test
    public void refusesAFolderThatIsNotThereAndALocationOutsideTheRoot()
    {
        assertTrue(ToolResult.isErrorPayload(list("path", rooted("absent"))));
        assertTrue(ToolResult.isErrorPayload(list("path", "/etc")));
        assertTrue(ToolResult.isErrorPayload(list("path", "nosuchroot/sub")));
    }

    @Test
    public void refusesADepthBeyondTheWalkLimit()
    {
        assertTrue(ToolResult.isErrorPayload(list("path", rooted("."), "depth", "99")));
    }
}
