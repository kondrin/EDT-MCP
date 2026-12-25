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
import com.ditrix.edt.mcp.server.utils.RootTextFiles.FolderContent;

/** Deletes a folder created inside an Allowed root, with the human having seen what goes with it. */
public class DeleteAllowedFolderTool implements IMcpTool
{
    public static final String NAME = "delete_allowed_folder";

    private static final String RECURSIVE = "recursive";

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

    public DeleteAllowedFolderTool()
    {
        this((toolName, preview) -> DestructiveConsentGate.getInstance().requireConsent(toolName, preview));
    }

    /** The seam of {@link #DeleteAllowedFolderTool()}. */
    DeleteAllowedFolderTool(ConsentRequester consentRequester)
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
        return "Deletes a folder created INSIDE an Allowed root, addressed as '<root>/<relative"
            + " path>'. A root itself is never a target, and neither is a folder holding an EDT"
            + " project (that is delete_project's job). A non-empty folder needs recursive=true, and"
            + " windowed EDT first shows how many files, folders and bytes would go; a refusal"
            + " deletes nothing. Full parameters and examples: call"
            + " get_tool_guide('delete_allowed_folder').";
    }

    @Override
    public String getInputSchema()
    {
        return JsonSchemaBuilder.object()
            .stringProperty("path", AllowedRoots.describe("Folder to delete."), true)
            .booleanProperty(RECURSIVE, "Remove the folder together with everything below it."
                + " Without it a non-empty folder is refused. Default false.")
            .build();
    }

    @Override
    public String execute(Map<String, String> params)
    {
        try
        {
            String value = JsonUtils.extractStringArgument(params, "path");
            boolean recursive = JsonUtils.extractBooleanArgument(params, RECURSIVE, false, true);
            AllowedRoots.Location location = AllowedRoots.resolve(value, "path");
            FolderContent preview = RootTextFiles.folderPreview(location, recursive);
            DestructiveConsentGate.ConsentDecision decision =
                consentRequester.request(NAME, consent(preview, location));
            if (decision != DestructiveConsentGate.ConsentDecision.ALLOW)
            {
                return ToolResult.error(NAME + ": "
                    + DestructiveConsentGate.consentDeniedMessage(decision, NAME)
                    + " Nothing was deleted, and " + location.display() + " is still there.")
                    .toJson();
            }
            FolderContent removed = RootTextFiles.deleteFolder(location, recursive);
            return "## " + location.display() + '\n' + "Deleted the folder and " + removed.describe()
                + ". Nothing here is recoverable through this server; list_allowed_root no longer"
                + " shows it.";
        }
        catch (Exception e)
        {
            return ToolResult.error(NAME + ": " + RootTextFiles.withRootHint(e.getMessage())).toJson();
        }
    }

    /** What the human authorizes: the folder and the whole inventory that goes with it. */
    private static ConsentPreview consent(FolderContent content, AllowedRoots.Location location)
    {
        return new ConsentPreview("Delete a folder from an Allowed root",
            location.display() + " and " + content.describe() + ". Not recoverable.",
            content.files() + content.folders() + 1, List.of(location.display()));
    }
}
