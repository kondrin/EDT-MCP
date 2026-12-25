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
import com.ditrix.edt.mcp.server.utils.ConsentPreview;
import com.ditrix.edt.mcp.server.utils.DestructiveConsentGate;
import com.ditrix.edt.mcp.server.utils.RootTextFiles;

/** Deletes one file inside a named Allowed root, after the human has seen what goes. */
public class DeleteAllowedFileTool implements IMcpTool
{
    public static final String NAME = "delete_allowed_file";

    /**
     * Asks the destructive-consent gate. A test seam: production delegates to
     * {@link DestructiveConsentGate#getInstance()}, while a unit test substitutes a requester
     * answering REJECT or TIMEOUT to prove the delete never runs.
     */
    @FunctionalInterface
    interface ConsentRequester
    {
        /**
         * @param toolName the gated tool's name
         * @param preview what the user is being asked to authorize
         * @return the verdict
         */
        DestructiveConsentGate.ConsentDecision request(String toolName, ConsentPreview preview);
    }

    private final ConsentRequester consentRequester;

    public DeleteAllowedFileTool()
    {
        this((toolName, preview) -> DestructiveConsentGate.getInstance().requireConsent(toolName, preview));
    }

    /** The seam of {@link #DeleteAllowedFileTool()}. */
    DeleteAllowedFileTool(ConsentRequester consentRequester)
    {
        this.consentRequester = consentRequester;
    }

    @Override
    public String getName()
    {
        return NAME;
    }

    @Override
    public String getDescription()
    {
        return "Deletes ONE file inside an Allowed root, addressed as '<root>/<relative path>'. The"
            + " content is gone: there is no recycle bin, no undo and no previous revision here, so"
            + " windowed EDT shows the path and size and asks for consent first, and a refusal deletes"
            + " nothing. A folder is refused, and so is a tree: this tool never removes more than the"
            + " one path it was given. Full parameters and examples: call"
            + " get_tool_guide('delete_allowed_file').";
    }

    @Override
    public String getInputSchema()
    {
        return JsonSchemaBuilder.object()
            .stringProperty("path", AllowedRoots.describe("The single file to delete."), true)
            .build();
    }

    @Override
    public String execute(Map<String, String> params)
    {
        try
        {
            String value = JsonUtils.extractStringArgument(params, "path");
            AllowedRoots.Location location = AllowedRoots.resolve(value, "path");
            long bytes = RootTextFiles.requireFile(location);
            DestructiveConsentGate.ConsentDecision decision =
                consentRequester.request(NAME, preview(location, bytes));
            if (decision != DestructiveConsentGate.ConsentDecision.ALLOW)
            {
                return ToolResult.error(NAME + ": "
                    + DestructiveConsentGate.consentDeniedMessage(decision, NAME)
                    + " Nothing was deleted, and " + location.display() + " is still there.")
                    .toJson();
            }
            long removed = RootTextFiles.removeFile(location);
            return "## " + location.display() + '\n' + "Deleted " + removed + " bytes. The content is"
                + " not recoverable through this server; list_allowed_root no longer shows the file.";
        }
        catch (Exception e)
        {
            return ToolResult.error(NAME + ": " + RootTextFiles.withRootHint(e.getMessage())).toJson();
        }
    }

    /** What the human authorizes: the one path, its size, and that it is the only thing going. */
    private static ConsentPreview preview(AllowedRoots.Location location, long bytes)
    {
        return new ConsentPreview("Delete one file from an Allowed root",
            location.display() + " (" + bytes + " bytes). The content is not recoverable.",
            1, List.of(location.display()));
    }
}
