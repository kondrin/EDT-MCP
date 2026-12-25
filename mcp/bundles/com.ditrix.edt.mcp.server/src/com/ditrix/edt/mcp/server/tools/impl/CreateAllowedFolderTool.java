// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 DitriX
package com.ditrix.edt.mcp.server.tools.impl;

import java.util.List;
import java.util.Map;

import com.ditrix.edt.mcp.server.protocol.JsonSchemaBuilder;
import com.ditrix.edt.mcp.server.protocol.JsonUtils;
import com.ditrix.edt.mcp.server.protocol.ToolResult;
import com.ditrix.edt.mcp.server.tools.IMcpTool;
import com.ditrix.edt.mcp.server.utils.AllowedRoots;
import com.ditrix.edt.mcp.server.utils.RootTextFiles;

/** Creates a folder inside a named Allowed root. */
public class CreateAllowedFolderTool implements IMcpTool
{
    public static final String NAME = "create_allowed_folder";

    @Override
    public String getName()
    {
        return NAME;
    }

    @Override
    public String getDescription()
    {
        return "Creates a folder, and any missing folder above it, inside an Allowed root, addressed as"
            + " '<root>/<relative path>', so files can be laid out before they are written; an existing"
            + " folder is reported as such and nothing is changed. It deletes nothing."
            + " Full parameters and examples: call get_tool_guide('create_allowed_folder').";
    }

    @Override
    public String getInputSchema()
    {
        return JsonSchemaBuilder.object()
            .stringProperty("path", AllowedRoots.describe("Folder to create."), true)
            .build();
    }

    @Override
    public String execute(Map<String, String> params)
    {
        try
        {
            String value = JsonUtils.extractStringArgument(params, "path");
            AllowedRoots.Location location = AllowedRoots.resolve(value, "path");
            List<String> created = RootTextFiles.createFolder(location);
            if (created.isEmpty())
            {
                return "## " + location.display() + '\n'
                    + "The folder already exists; nothing was created.";
            }
            return "## " + location.display() + '\n'
                + "Created folders: " + String.join(", ", created) + '.';
        }
        catch (Exception e)
        {
            return ToolResult.error(NAME + ": " + RootTextFiles.withRootHint(e.getMessage())).toJson();
        }
    }
}
