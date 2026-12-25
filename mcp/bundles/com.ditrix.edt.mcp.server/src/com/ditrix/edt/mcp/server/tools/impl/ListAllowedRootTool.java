// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 DitriX
package com.ditrix.edt.mcp.server.tools.impl;

import java.util.List;
import java.util.Map;

import com.ditrix.edt.mcp.server.protocol.JsonNumbers;
import com.ditrix.edt.mcp.server.protocol.JsonSchemaBuilder;
import com.ditrix.edt.mcp.server.protocol.JsonUtils;
import com.ditrix.edt.mcp.server.protocol.McpKeys;
import com.ditrix.edt.mcp.server.protocol.ToolResult;
import com.ditrix.edt.mcp.server.tools.IMcpTool;
import com.ditrix.edt.mcp.server.utils.AllowedRoots;
import com.ditrix.edt.mcp.server.utils.MarkdownUtils;
import com.ditrix.edt.mcp.server.utils.Pagination;
import com.ditrix.edt.mcp.server.utils.RootTextFiles;

/** Lists the text files and folders inside a named Allowed root. */
public class ListAllowedRootTool implements IMcpTool
{
    public static final String NAME = "list_allowed_root";

    private static final String DEPTH = "depth";
    private static final String OFFSET = "offset";

    @Override
    public String getName()
    {
        return NAME;
    }

    @Override
    public String getDescription()
    {
        return "Lists files and folders inside an Allowed root, addressed as '<root>/<relative path>',"
            + " with sizes and modification times; read a file with read_allowed_file, write one with"
            + " write_allowed_file. Without path it answers with the configured root names. Full"
            + " parameters and examples: call get_tool_guide('list_allowed_root').";
    }

    @Override
    public String getInputSchema()
    {
        return JsonSchemaBuilder.object()
            .stringProperty("path", AllowedRoots.describe("Folder to list; empty lists the root names."))
            .integerProperty(DEPTH, "Levels below the folder to walk, 1.."
                + RootTextFiles.MAX_LIST_DEPTH + "; default 1.")
            .integerProperty(OFFSET, "Zero-based first entry of the page; default 0.")
            .integerProperty(McpKeys.LIMIT, "Entries per page, default 100, maximum 1000.")
            .build();
    }

    @Override
    public String execute(Map<String, String> params)
    {
        try
        {
            String value = JsonUtils.extractStringArgument(params, "path");
            if (value == null || value.isBlank())
            {
                return rootsAnswer();
            }
            int depth = JsonNumbers.extractStrictInt(params, DEPTH, 1, 1, RootTextFiles.MAX_LIST_DEPTH);
            int offset = JsonNumbers.extractStrictInt(params, OFFSET, 0, 0, Integer.MAX_VALUE);
            int limit = Pagination.clampLimit(
                JsonNumbers.extractStrictInt(params, McpKeys.LIMIT, Pagination.DEFAULT_LIMIT, 1,
                    Integer.MAX_VALUE), Pagination.MAX_LIMIT);
            List<RootTextFiles.Entry> entries = RootTextFiles.list(
                AllowedRoots.resolve(value, "path"), depth);
            int total = entries.size();
            List<RootTextFiles.Entry> page = entries.subList(Math.min(offset, total),
                Math.min(offset + limit, total));
            StringBuilder answer = new StringBuilder("## ").append(value).append('\n');
            answer.append(MarkdownUtils.tableHeader("Location", "Type", "Bytes", "Modified")).append('\n');
            for (RootTextFiles.Entry entry : page)
            {
                answer.append(MarkdownUtils.tableRow(MarkdownUtils.escapeForTable(entry.location()),
                    entry.directory() ? "dir" : "file",
                    entry.directory() ? "" : Long.toString(entry.bytes()),
                    MarkdownUtils.escapeForTable(entry.modified()))).append('\n');
            }
            if (page.isEmpty())
            {
                answer.append("_No entries._\n");
            }
            return answer.append('\n').append(Pagination.pageNotice(offset, page.size(), total))
                .append(total > RootTextFiles.MAX_LIST_ENTRIES ? Pagination.limitReachedNotice(
                    RootTextFiles.MAX_LIST_ENTRIES) : "").toString();
        }
        catch (Exception e)
        {
            return ToolResult.error(NAME + ": " + RootTextFiles.withRootHint(e.getMessage())).toJson();
        }
    }

    /** The root names only: their folders stay on this machine. */
    private static String rootsAnswer()
    {
        List<String> names = AllowedRoots.names();
        if (names.isEmpty())
        {
            return AllowedRoots.advice();
        }
        return "## Allowed roots\n" + MarkdownUtils.cappedList(names) + '\n'
            + "Pass one as '<root>/<relative path>'; list its contents with"
            + " list_allowed_root(path='<root>').";
    }
}
