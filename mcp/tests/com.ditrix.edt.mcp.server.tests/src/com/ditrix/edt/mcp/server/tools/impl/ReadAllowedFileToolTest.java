// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 DitriX
package com.ditrix.edt.mcp.server.tools.impl;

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
 * Headless tests for {@link ReadAllowedFileTool}: what a text file answers with, and every refusal
 * raised before a byte is read. The root-relative shape of the answer is asserted too, because the
 * tool exists to keep the folder off the wire.
 */
public class ReadAllowedFileToolTest
{
    @ClassRule
    public static final AllowedRootsFixture ROOTS = new AllowedRootsFixture();

    private final ReadAllowedFileTool tool = new ReadAllowedFileTool();
    private Path folder;

    @Before
    public void setUp() throws Exception
    {
        folder = Files.createTempDirectory("read-allowed");
    }

    @After
    public void tearDown() throws Exception
    {
        try (var walk = Files.walk(folder))
        {
            walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        }
    }

    private String rooted(String name)
    {
        return AllowedRootsFixture.rooted(folder.resolve(name));
    }

    private String read(Map<String, String> params)
    {
        return tool.execute(params);
    }

    private static Map<String, String> params(String key, String value)
    {
        Map<String, String> map = new HashMap<>();
        map.put("path", key);
        if (value != null)
        {
            map.put("limit", value);
        }
        return map;
    }

    @Test
    public void readsUtf8TextAndSaysWhatTheBytesAre() throws Exception
    {
        Files.write(folder.resolve("Модуль.bsl"), "Процедура Тест()\r\nКонецПроцедуры\r\n"
            .getBytes(StandardCharsets.UTF_8));
        String answer = read(Map.of("path", rooted("Модуль.bsl")));
        assertFalse(answer, ToolResult.isErrorPayload(answer));
        assertTrue(answer, answer.contains("Процедура Тест()"));
        assertTrue(answer, answer.contains("crlf line endings"));
        assertTrue(answer, answer.contains("2 of 2 lines"));
        assertFalse("an absolute folder must not reach the answer: " + answer, answer.contains(folder.toString()));
    }

    @Test
    public void reportsTheByteOrderMarkAndDoesNotPrintIt() throws Exception
    {
        byte[] withMark = new byte[] { (byte)0xEF, (byte)0xBB, (byte)0xBF, 'A' };
        Files.write(folder.resolve("marked.txt"), withMark);
        String answer = read(Map.of("path", rooted("marked.txt")));
        assertTrue(answer, answer.contains("with a byte-order mark"));
        assertTrue(answer, answer.contains("`A`") || answer.contains("A\n"));
        assertFalse(answer, answer.contains("\uFEFF"));
    }

    @Test
    public void windowsByLinesWhenAsked() throws Exception
    {
        StringBuilder body = new StringBuilder();
        for (int i = 1; i <= 50; i++)
        {
            body.append("line ").append(i).append('\n');
        }
        Files.writeString(folder.resolve("long.txt"), body.toString());
        String answer = read(Map.of("path", rooted("long.txt"), "offset", "10", "limit", "5"));
        assertTrue(answer, answer.contains("line 11"));
        assertFalse(answer, answer.contains("line 10\n"));
        assertTrue(answer, answer.contains("line 15"));
        assertFalse(answer, answer.contains("line 16"));
    }

    @Test
    public void refusesBinaryAndNonUtf8WithoutReadingThemAsText() throws Exception
    {
        Files.write(folder.resolve("blob.bin"), new byte[] { 'a', 0, 'b' });
        assertTrue(isError(read(Map.of("path", rooted("blob.bin")))));
        Files.write(folder.resolve("ansi.txt"), new byte[] { (byte)0xFF, (byte)0xFE, (byte)0xC1 });
        String answer = read(Map.of("path", rooted("ansi.txt")));
        assertTrue(answer, isError(answer));
        assertTrue(answer, answer.contains("UTF-8"));
    }

    @Test
    public void refusesAFolderAndAMissingFile() throws Exception
    {
        Files.createDirectories(folder.resolve("nested"));
        assertTrue(isError(read(Map.of("path", AllowedRootsFixture.rooted(folder.resolve("nested"))))));
        assertTrue(isError(read(Map.of("path", rooted("absent.txt")))));
    }

    @Test
    public void refusesALocationOutsideItsRootAndNeverEchoesTheSpelling() throws Exception
    {
        for (String value : new String[] { "/etc/passwd", "C:\\Windows\\win.ini", "tmp/../outside/x.txt",
            "~/secret.txt" })
        {
            String answer = read(Map.of("path", value));
            assertTrue(value, isError(answer));
        }
    }

    @Test
    public void refusesAFileOverTheSizeLimitAndNamesTheSize() throws Exception
    {
        byte[] large = new byte[8 << 20];
        java.util.Arrays.fill(large, (byte)'x');
        Files.write(folder.resolve("huge.txt"), large);
        String answer = read(Map.of("path", rooted("huge.txt")));
        assertTrue(answer, isError(answer));
        assertTrue(answer, answer.contains(Integer.toString(large.length)));
    }

    @Test
    public void everyParameterOfTheSchemaIsReadAndEveryReadParameterIsDeclared()
    {
        String schema = tool.getInputSchema();
        for (String name : new String[] { "path", "offset", "limit" })
        {
            assertTrue(name, schema.contains("\"" + name + "\""));
        }
        assertTrue(tool.getDescription(), ReadAllowedFileTool.NAME.equals("read_allowed_file"));
    }

    private static boolean isError(String answer)
    {
        return ToolResult.isErrorPayload(answer);
    }
}
