/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.entity.ai;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public enum GoalType {
    MOVE,
    LOOK,
    JUMP,
    TARGET,
    UNKNOWN_BEHAVIOR;

}
