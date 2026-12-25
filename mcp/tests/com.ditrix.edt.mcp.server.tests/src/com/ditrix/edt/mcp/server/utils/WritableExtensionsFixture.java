// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 DitriX
package com.ditrix.edt.mcp.server.utils;

import org.eclipse.core.runtime.preferences.InstanceScope;
import org.junit.rules.ExternalResource;

import com.ditrix.edt.mcp.server.Activator;

/**
 * Puts a Writable extensions value in force for a test, the way a user fills the field, and puts
 * back whatever was there after. An unconfigured stand writes nothing, so a test that writes has to
 * say what it lets through instead of leaning on a default.
 */
public final class WritableExtensionsFixture extends ExternalResource
{
    private static final String KEY = ToolPreferences.PREF_WRITABLE_EXTENSIONS;
    private final String value;
    private String previous;

    /**
     * @param value the extensions to allow for the rule's lifetime, {@code ""} for none
     */
    public WritableExtensionsFixture(String value)
    {
        this.value = value;
    }

    @Override
    protected void before()
    {
        var node = InstanceScope.INSTANCE.getNode(Activator.PLUGIN_ID);
        previous = node.get(KEY, null);
        node.put(KEY, value);
    }

    @Override
    protected void after()
    {
        var node = InstanceScope.INSTANCE.getNode(Activator.PLUGIN_ID);
        if (previous == null)
        {
            node.remove(KEY);
        }
        else
        {
            node.put(KEY, previous);
        }
    }
}
