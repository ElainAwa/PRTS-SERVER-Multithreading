/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.commit;

/**
 * Writes one identity line per update when the per-update identity trace property is set.
 *
 * <p>The line carries the identity a later reconciliation needs: world id, entity uuid, object
 * generation and update tick, plus the ticket or effect reference of the step that produced it.
 * Nothing is written while the property is off, which is the default.
 */
public final class UpdateIdentityTrace {

    private static final String PROPERTY = "arclight.prts.updateIdentityTrace";
    private static final boolean ON = Boolean.getBoolean(PROPERTY);

    private UpdateIdentityTrace() {
    }

    /** Whether identity lines are enabled for this process. */
    public static boolean on() {
        return ON;
    }

    /** Writes one line; {@code updateId} may be empty for steps keyed only by ticket or effect. */
    public static void line(String kind, String updateId, String... fields) {
        if (!ON) {
            return;
        }
        StringBuilder text = new StringBuilder("[PRTS-ID] kind=").append(kind);
        if (updateId != null && !updateId.isEmpty()) {
            text.append(" updateId=").append(updateId);
        }
        for (String field : fields) {
            text.append(' ').append(field);
        }
        System.out.println(text);
    }
}
