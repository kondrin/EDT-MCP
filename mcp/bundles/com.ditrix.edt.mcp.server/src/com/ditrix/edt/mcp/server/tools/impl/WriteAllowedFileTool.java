// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 DitriX
package com.ditrix.edt.mcp.server.tools.impl;

import java.util.Map;

import com.ditrix.edt.mcp.server.protocol.JsonSchemaBuilder;
import com.ditrix.edt.mcp.server.protocol.JsonUtils;
import com.ditrix.edt.mcp.server.protocol.ToolResult;
import com.ditrix.edt.mcp.server.tools.IMcpTool;
import com.ditrix.edt.mcp.server.utils.AllowedRoots;
import com.ditrix.edt.mcp.server.utils.RootTextFiles;

/** Writes a text file inside a named Allowed root. */
public class WriteAllowedFileTool implements IMcpTool
{
    public static final String NAME = "write_allowed_file";

    private static final String CONTENT = "content";
    private static final String ALLOW_REPLACE = "allowReplace";

    @Override
    public String getName()
    {
        return NAME;
    }

    @Override
    public String getDescription()
    {
        return "Writes a whole text file inside an Allowed root, addressed as '<root>/<relative path>',"
            + " byte for byte as UTF-8. The file name must carry an extension, and that extension must"
            + " be one the user listed in Writable extensions (EDT Preferences > MCP Server);"
            + " executables are never writable, listed or not. A path that already holds a file is"
            + " refused until the caller says allowReplace=true; a missing parent folder is created"
            + " and named in the answer. Full parameters and examples: call"
            + " get_tool_guide('write_allowed_file').";
    }

    @Override
    public String getInputSchema()
    {
        return JsonSchemaBuilder.object()
            .stringProperty("path", AllowedRoots.describe("File to write."), true)
            .stringProperty(CONTENT, "The whole new text of the file, as it should be on disk."
                + " Pass an empty string to write an empty file.", true)
            .booleanProperty(ALLOW_REPLACE, "Replace the file already at this path; without it an"
                + " existing file is left untouched. Default false.")
            .build();
    }

    @Override
    public String execute(Map<String, String> params)
    {
        try
        {
            String value = JsonUtils.extractStringArgument(params, "path");
            String content = JsonUtils.extractStringArgument(params, CONTENT);
            boolean allowReplace = JsonUtils.extractBooleanArgument(params, ALLOW_REPLACE, false, true);
            RootTextFiles.Written written = RootTextFiles.write(AllowedRoots.resolve(value, "path"), content,
                allowReplace ? RootTextFiles.Mode.REPLACE : RootTextFiles.Mode.CREATE);
            StringBuilder answer = new StringBuilder("## ").append(written.location()).append('\n')
                .append(written.replaced() ? "Replaced " : "Created ").append(written.bytes())
                .append(" bytes, ").append(written.eol()).append(" line endings.");
            if (!written.createdFolders().isEmpty())
            {
                answer.append("\n\nCreated folders: ").append(String.join(", ", written.createdFolders()))
                    .append(". Check the path was the one intended.");
            }
            answer.append(written.replaced() ? " The previous content is gone; read_allowed_file now"
                + " returns this text." : " Read it back with read_allowed_file(path='"
                + written.location() + "').");
            return answer.toString();
        }
        catch (Exception e)
        {
            return ToolResult.error(NAME + ": " + RootTextFiles.withRootHint(e.getMessage())).toJson();
        }
    }
}
