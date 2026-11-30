/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.plan;

import io.izzel.arclight.common.prts.kernel.codes.RejectCode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Publishes the plans of the recent ticks and answers the two questions the layers around the
 * planning period ask: what the next tick plans with, and which order a commit that was reached now
 * belongs to. The history is bounded: an order that fell out of it is answered as unknown. */
public final class TickPlanStore {

    /** The plan and the step that ordered one commit. */
    public record StepRef(long planSequence, int position, boolean intent, String nodeKey) {
    }

    /** The control plane of one tick as the next planning period consumes it: the share margin left,
     * the two hit counts, the reserve that remains, the degradation state and the identity of the
     * world set it was taken on. A frame that was never taken is missing rather than zero. */
    public record Control(boolean observed, long tickIndex, long planSequence,
                          long worldSetGeneration, double minMarginMs, long overrunHits,
                          long waitBoundHits, double reserveRemainingMs, String degradeState) {

        public static Control missing() {
            return new Control(false, 0L, 0L, 0L, 0.0, 0L, 0L, 0.0, "unplanned");
        }

        public static Control of(long tickIndex, long planSequence, long worldSetGeneration,
                                 double minMarginMs, long overrunHits, long waitBoundHits,
                                 double reserveRemainingMs, String degradeState) {
            return new Control(true, tickIndex, planSequence, worldSetGeneration, minMarginMs,
                overrunHits, waitBoundHits, reserveRemainingMs,
                degradeState == null ? "none" : degradeState);
        }
    }

    private final int historyCap;
    private final Map<Long, TickPlan> history = new LinkedHashMap<>();
    private Control control = Control.missing();
    private TickPlan latest;
    private long built;
    private long failures;
    private long rebuilds;
    private long bootstrapSkips;
    private long unknownSites;
    private long unresolved;
    private RejectCode lastFailure;
    private Feedback feedback = Feedback.none();
    private long feedbackFailures;
    private long feedbackUnknownSites;
    /** The lifecycle a plan was published in; a reset starts another one and retires the plans before it. */
    private long lifecycle;
    /** The key to step index of the newest plan, built once and dropped when another plan becomes
     * newest; a miss falls back to the bounded scan so an older plan is still answerable. */
    private volatile PlanIndex newestIndex;

    private record PlanIndex(long planSequence, Map<String, Map<String, StepRef>> pairs) {
    }

    /** The last pair prefix this store built: every row of one tick resolves against the same
     * world and domain, so the prefix is built once per pair and not once per row. */
    private volatile PairMemo lastPair;

    private record PairMemo(String worldId, String domainId, String key) {
    }

    private String pairKey(String worldId, String domainId) {
        PairMemo last = lastPair;
        if (last != null && last.worldId().equals(worldId) && last.domainId().equals(domainId)) {
            return last.key();
        }
        String key = worldId + "\u0000" + domainId;
        lastPair = new PairMemo(worldId, domainId, key);
        return key;
    }

    public TickPlanStore(int historyCap) {
        this.historyCap = Math.max(1, historyCap);
    }

    /** Publishes one plan; a world set that differs from the previous plan is counted as a rebuild. */
    public void publish(TickPlan plan) {
        if (plan == null) {
            return;
        }
        if (latest != null && latest.worldSetGeneration() != plan.worldSetGeneration()) {
            rebuilds++;
        }
        latest = plan;
        built++;
        unknownSites += plan.unknownSites();
        history.put(plan.planSequence(), plan);
        while (history.size() > historyCap) {
            Long oldest = history.keySet().iterator().next();
            history.remove(oldest);
        }
    }

    /** Publishes the frame the next tick consumes. It is published once per tick whatever the plan
     * build did, because a refused build must not leave the next one without an input. */
    public void noteControl(Control frame) {
        if (frame != null) {
            control = frame;
        }
    }

    /** Records a build the planning period refused. */
    public void noteFailure(RejectCode code) {
        failures++;
        lastFailure = code;
    }

    /** Records a tick without a control frame to plan from. */
    public void noteBootstrapSkip() {
        bootstrapSkips++;
    }

    public TickPlan latest() {
        return latest;
    }

    public TickPlan planOf(long planSequence) {
        return history.get(planSequence);
    }

    public List<TickPlan> recent() {
        return new ArrayList<>(history.values());
    }

    /** The frame the next tick plans with. */
    public Control control() {
        return control;
    }

    /** The lifecycle the history belongs to. A report that names an earlier one is refused instead of
     * being matched to a plan of this lifecycle that reused its sequence. */
    public long lifecycle() {
        return lifecycle;
    }

    /** Resolves the order of one commit in the exact plan and lifecycle a reporter names. A plan that
     * fell out of the bounded history, a lifecycle the store has left and a key the plan does not carry
     * all answer nothing: this path never falls back to the newest plan that reused the key. */
    public StepRef resolveIn(long planSequence, long lifecycle, String worldId, String domainId,
                             String nodeKey) {
        TickPlan plan = lifecycle == this.lifecycle ? history.get(planSequence) : null;
        if (plan != null) {
            for (TickPlan.CommitStep step : plan.commitOrder()) {
                if (step.worldId().equals(worldId) && step.domainId().equals(domainId)
                    && step.nodeKey().equals(nodeKey)) {
                    return new StepRef(plan.planSequence(), step.position(), step.intent(),
                        step.nodeKey());
                }
            }
        }
        return null;
    }

    /** The commit order of the exact plan and lifecycle a seal names, as an immutable copy; a plan
     * that fell out of the bounded history and a lifecycle the store has left both answer null, and
     * this path never falls back to the newest plan that reused the sequence. */
    public List<TickPlan.CommitStep> orderIn(long planSequence, long lifecycle) {
        TickPlan plan = lifecycle == this.lifecycle ? history.get(planSequence) : null;
        return plan == null ? null : List.copyOf(plan.commitOrder());
    }

    /** Resolves the order of one commit by the key its job declared, newest plan first. The newest
     * plan is indexed once; older plans are only scanned when the key is not in it. */
    public StepRef resolve(String worldId, String domainId, String nodeKey) {
        List<TickPlan> plans = new ArrayList<>(history.values());
        if (plans.isEmpty()) {
            unresolved++;
            return null;
        }
        TickPlan newest = plans.get(plans.size() - 1);
        PlanIndex index = newestIndex;
        if (index == null || index.planSequence() != newest.planSequence()) {
            Map<String, Map<String, StepRef>> pairs = new java.util.HashMap<>();
            for (TickPlan.CommitStep step : newest.commitOrder()) {
                pairs.computeIfAbsent(pairKey(step.worldId(), step.domainId()),
                    key -> new java.util.HashMap<>()).putIfAbsent(step.nodeKey(),
                    new StepRef(newest.planSequence(), step.position(), step.intent(),
                        step.nodeKey()));
            }
            index = new PlanIndex(newest.planSequence(), pairs);
            newestIndex = index;
        }
        Map<String, StepRef> byNode = index.pairs().get(pairKey(worldId, domainId));
        StepRef hit = byNode == null ? null : byNode.get(nodeKey);
        if (hit != null) {
            return hit;
        }
        for (int at = plans.size() - 2; at >= 0; at--) {
            TickPlan plan = plans.get(at);
            for (TickPlan.CommitStep step : plan.commitOrder()) {
                if (step.worldId().equals(worldId) && step.domainId().equals(domainId)
                    && step.nodeKey().equals(nodeKey)) {
                    return new StepRef(plan.planSequence(), step.position(), step.intent(),
                        step.nodeKey());
                }
            }
        }
        unresolved++;
        return null;
    }

    public int historySize() {
        return history.size();
    }

    public int historyCap() {
        return historyCap;
    }

    public long plansBuilt() {
        return built;
    }

    public long failures() {
        return failures;
    }

    public long rebuilds() {
        return rebuilds;
    }

    public long bootstrapSkips() {
        return bootstrapSkips;
    }

    public long unknownSites() {
        return unknownSites;
    }

    public long unresolvedLookups() {
        return unresolved;
    }

    public RejectCode lastFailure() {
        return lastFailure;
    }

    /** The planning period's own readings of one tick, as the next planning period consumes them.
     * A frame is tick scoped by construction: it names the tick it was taken on and says its window
     * is one tick long. The planner refuses a frame whose scope is not the tick, because a window
     * statistic may not become a plan input. */
    public record Feedback(boolean observed, String scope, long tickIndex, long planSequence,
                           long tickFailures, long tickUnknownSites, long totalFailures,
                           long totalUnknownSites, double failureRate) {

        public static final String TICK = "tick";

        public static final String WINDOW = "window";

        public static Feedback none() {
            return new Feedback(false, TICK, 0L, 0L, 0L, 0L, 0L, 0L, 0.0);
        }

        public static Feedback tick(long tickIndex, long planSequence, long tickFailures,
                                    long tickUnknownSites, long totalFailures,
                                    long totalUnknownSites, double failureRate) {
            return new Feedback(true, TICK, tickIndex, planSequence, tickFailures, tickUnknownSites,
                totalFailures, totalUnknownSites, failureRate);
        }

        /** A frame taken over a longer window. It exists so the refusal of one can be driven; no
         * production path builds it. */
        public static Feedback overWindow(long tickIndex, long windowTicks, double failureRate) {
            return new Feedback(true, WINDOW, tickIndex, 0L, 0L, 0L, 0L, 0L, failureRate);
        }

        public boolean tickScoped() {
            return TICK.equals(scope);
        }
    }

    /** Takes the frame the next planning period consumes: the counters of this tick and their
     * deltas against the frame taken last. */
    public void takeFeedback(long tickIndex, long planSequence) {
        long tickFailures = failures - feedbackFailures;
        long tickUnknown = unknownSites - feedbackUnknownSites;
        feedbackFailures = failures;
        feedbackUnknownSites = unknownSites;
        feedback = Feedback.tick(tickIndex, planSequence, tickFailures, tickUnknown, failures,
            unknownSites, failureRate());
    }

    /** Publishes a frame directly. The self check drives the window-scoped refusal through it. */
    public void noteFeedback(Feedback frame) {
        if (frame != null) {
            feedback = frame;
        }
        feedbackFailures = failures;
        feedbackUnknownSites = unknownSites;
    }

    /** The frame the next planning period consumes. */
    public Feedback feedback() {
        return feedback;
    }

    /** The share of ticks whose plan build was refused. It is a reading: no decision reads it. */
    public double failureRate() {
        long attempts = built + failures + bootstrapSkips;
        return attempts == 0L ? 0.0 : (double) failures / (double) attempts;
    }

    public void reset() {
        history.clear();
        control = Control.missing();
        latest = null;
        built = 0L;
        failures = 0L;
        rebuilds = 0L;
        bootstrapSkips = 0L;
        unknownSites = 0L;
        unresolved = 0L;
        lastFailure = null;
        feedback = Feedback.none();
        feedbackFailures = 0L;
        feedbackUnknownSites = 0L;
        lifecycle++;
    }
}
