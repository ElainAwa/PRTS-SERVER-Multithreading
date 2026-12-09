/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.jobs;

import java.util.List;

/** Runs the pure planning tasks of one freeze on the shared CPU system and waits for every task to
 * end. The tasks only build objects from frozen declarations; the caller keeps ordering, numbering
 * and budget accounting on its own thread. A fanout that cannot reach a worker runs the task on the
 * caller, so a planning point never leaves a slice unbuilt. */
@FunctionalInterface
public interface PlanFanout {

    void runAll(List<Runnable> tasks);

    /** The in-thread fanout: every task runs on the caller in list order. */
    PlanFanout INLINE = tasks -> tasks.forEach(Runnable::run);
}
