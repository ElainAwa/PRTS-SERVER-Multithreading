/* SPDX-License-Identifier: GPL-3.0-or-later */
package co.aikar.timings;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
final class TimingIdentifier {
    static final java.util.Map<java.lang.String, co.aikar.timings.TimingIdentifier.TimingGroup> GROUP_MAP = null;
    final java.lang.String group = null;
    final java.lang.String name = null;
    final co.aikar.timings.TimingHandler groupHandler = null;

    TimingIdentifier(java.lang.String arg0, java.lang.String arg1, co.aikar.timings.Timing arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    static co.aikar.timings.TimingIdentifier.TimingGroup getGroup(java.lang.String arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean equals(java.lang.Object arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int hashCode() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String toString() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    static class TimingGroup {
        final int id = 0;
        final java.lang.String name = null;
        final java.util.List<co.aikar.timings.TimingHandler> handlers = null;

        private TimingGroup(java.lang.String arg0) {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public boolean equals(java.lang.Object arg0) {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public int hashCode() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }
    }
}
