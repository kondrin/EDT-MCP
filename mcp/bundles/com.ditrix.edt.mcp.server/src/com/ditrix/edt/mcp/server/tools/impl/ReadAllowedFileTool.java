// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 DitriX
package com.ditrix.edt.mcp.server.tools.impl;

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

/** Reads a text file inside a named Allowed root. */
public class ReadAllowedFileTool implements IMcpTool
{
    public static final String NAME = "read_allowed_file";

    private static final String OFFSET = "offset";

    @Override
    public String getName()
    {
        return NAME;
    }

    @Override
    public String getDescription()
    {
        return "Reads a UTF-8 text file inside an Allowed root, addressed as '<root>/<relative path>'; the"
            + " answer states the line endings and byte-order mark it found and returns lines unchanged,"
            + " so the text can be written back with write_allowed_file. Large files need offset and"
            + " limit. Full parameters and examples: call get_tool_guide('read_allowed_file').";
    }

    @Override
    public String getInputSchema()
    {
        return JsonSchemaBuilder.object()
            .stringProperty("path", AllowedRoots.describe("File to read."), true)
            .integerProperty(OFFSET, "Zero-based first line; default 0.")
            .integerProperty(McpKeys.LIMIT, "Lines to return; default all that fit the size limit.")
            .build();
    }

    @Override
    public String execute(Map<String, String> params)
    {
        try
        {
            String value = JsonUtils.extractStringArgument(params, "path");
            int offset = JsonNumbers.extractStrictInt(params, OFFSET, 0, 0, Integer.MAX_VALUE);
            int limit = JsonNumbers.extractStrictInt(params, McpKeys.LIMIT, 0, 0, Integer.MAX_VALUE);
            RootTextFiles.Text text = RootTextFiles.read(AllowedRoots.resolve(value, "path"), offset, limit);
            StringBuilder answer = new StringBuilder("## ").append(text.location()).append('\n')
                .append("*").append(text.lines().size()).append(" of ").append(text.totalLines())
                .append(" lines, ").append(text.bytes()).append(" bytes, ")
                .append(text.eol()).append(" line endings")
                .append(text.endsWithBreak() ? ", the last line is terminated" : ", the last line is not")
                .append(text.bom() ? ", with a byte-order mark" : "").append("*\n\n");
            String body = String.join("\n", text.lines());
            String fence = MarkdownUtils.codeBlockFence(body);
            answer.append(fence).append('\n').append(body).append('\n').append(fence).append('\n');
            int after = text.offset() + text.lines().size();
            if (after < text.totalLines())
            {
                answer.append(Pagination.pageNotice(text.offset(), text.lines().size(), text.totalLines()));
            }
            return answer.toString();
        }
        catch (Exception e)
        {
            return ToolResult.error(NAME + ": " + RootTextFiles.withRootHint(e.getMessage())).toJson();
        }
    }
}
