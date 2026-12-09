/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.plan;

import io.izzel.arclight.common.prts.kernel.codes.RejectCode;

import java.util.ArrayList;
import java.util.HashMap;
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
    private final LinkedHashMap<Long, PublishedPlan> history = new LinkedHashMap<>();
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
    private record Pair(String worldId, String domainId) {
    }

    /** Built lazily and retained only while its exact plan belongs to this store. */
    private static final class PublishedPlan {
        private final TickPlan plan;
        private volatile Map<Pair, Map<String, StepRef>> index;
        private volatile SortedStepMap singlePairFast;
        private volatile boolean fastChecked;

        private PublishedPlan(TickPlan plan) {
            this.plan = plan;
        }

        private SortedStepMap checkFastSinglePair() {
            if (!fastChecked) {
                List<TickPlan.CommitStep> steps = plan.commitOrder();
                int n = steps.size();
                if (n > 0) {
                    TickPlan.CommitStep first = steps.get(0);
                    String w = first.worldId();
                    String d = first.domainId();
                    boolean ok = first.position() == 0;
                    String prevKey = first.nodeKey();
                    for (int i = 1; ok && i < n; i++) {
                        TickPlan.CommitStep s = steps.get(i);
                        String nk = s.nodeKey();
                        if (s.position() != i
                            || (s.worldId() != w && !w.equals(s.worldId()))
                            || (s.domainId() != d && !d.equals(s.domainId()))
                            || prevKey.compareTo(nk) >= 0) {
                            ok = false;
                            break;
                        }
                        prevKey = nk;
                    }
                    if (ok) {
                        singlePairFast = new SortedStepMap(w, d, plan.planSequence(), steps);
                    }
                }
                fastChecked = true;
            }
            return singlePairFast;
        }

        private Map<String, StepRef> domainMap(Pair pair) {
            SortedStepMap fast = checkFastSinglePair();
            if (fast != null) {
                return fast.matchesPair(pair.worldId(), pair.domainId()) ? fast : null;
            }
            Map<Pair, Map<String, StepRef>> pairs = index;
            if (pairs == null) {
                pairs = buildIndex();
            }
            return pairs.get(pair);
        }

        private StepRef resolve(Pair pair, String nodeKey) {
            SortedStepMap fast = checkFastSinglePair();
            if (fast != null) {
                return fast.matchesPair(pair.worldId(), pair.domainId()) ? fast.get(nodeKey) : null;
            }
            Map<Pair, Map<String, StepRef>> pairs = index;
            if (pairs == null) {
                pairs = buildIndex();
            }
            Map<String, StepRef> nodes = pairs.get(pair);
            return nodes == null ? null : nodes.get(nodeKey);
        }

        private static final class SortedStepMap extends java.util.AbstractMap<String, StepRef> {
            private final String worldId;
            private final String domainId;
            private final long planSequence;
            private final List<TickPlan.CommitStep> steps;

            private SortedStepMap(String worldId, String domainId, long planSequence,
                                  List<TickPlan.CommitStep> steps) {
                this.worldId = worldId;
                this.domainId = domainId;
                this.planSequence = planSequence;
                this.steps = steps;
            }

            private boolean matchesPair(String w, String d) {
                return (w == worldId || worldId.equals(w)) && (d == domainId || domainId.equals(d));
            }

            @Override
            public StepRef get(Object key) {
                if (!(key instanceof String target)) {
                    return null;
                }
                int lo = 0;
                int hi = steps.size() - 1;
                while (lo <= hi) {
                    int mid = (lo + hi) >>> 1;
                    TickPlan.CommitStep s = steps.get(mid);
                    int cmp = s.nodeKey().compareTo(target);
                    if (cmp < 0) {
                        lo = mid + 1;
                    } else if (cmp > 0) {
                        hi = mid - 1;
                    } else {
                        return new StepRef(planSequence, s.position(), s.intent(), s.nodeKey());
                    }
                }
                return null;
            }

            @Override
            public boolean containsKey(Object key) {
                return get(key) != null;
            }

            @Override
            public int size() {
                return steps.size();
            }

            @Override
            public java.util.Set<Map.Entry<String, StepRef>> entrySet() {
                return new java.util.AbstractSet<>() {
                    @Override
                    public int size() {
                        return steps.size();
                    }

                    @Override
                    public java.util.Iterator<Map.Entry<String, StepRef>> iterator() {
                        return new java.util.Iterator<>() {
                            private int i;

                            @Override
                            public boolean hasNext() {
                                return i < steps.size();
                            }

                            @Override
                            public Map.Entry<String, StepRef> next() {
                                if (i >= steps.size()) {
                                    throw new java.util.NoSuchElementException();
                                }
                                TickPlan.CommitStep s = steps.get(i++);
                                StepRef ref = new StepRef(planSequence, s.position(), s.intent(),
                                    s.nodeKey());
                                return new SimpleImmutableEntry<>(s.nodeKey(), ref);
                            }
                        };
                    }
                };
            }
        }

        private synchronized Map<Pair, Map<String, StepRef>> buildIndex() {
            if (index != null) {
                return index;
            }
            List<TickPlan.CommitStep> steps = plan.commitOrder();
            Map<Pair, Map<String, StepRef>> pairs = new HashMap<>(4);
            String lastWorld = null;
            String lastDomain = null;
            Map<String, StepRef> lastNodes = null;
            int expectedNodes = Math.max(16, steps.size() * 2);
            for (TickPlan.CommitStep step : steps) {
                String worldId = step.worldId();
                String domainId = step.domainId();
                Map<String, StepRef> nodes;
                if (lastNodes != null && worldId.equals(lastWorld) && domainId.equals(lastDomain)) {
                    nodes = lastNodes;
                } else {
                    Pair pair = new Pair(worldId, domainId);
                    nodes = pairs.get(pair);
                    if (nodes == null) {
                        nodes = new HashMap<>(expectedNodes);
                        pairs.put(pair, nodes);
                    }
                    lastWorld = worldId;
                    lastDomain = domainId;
                    lastNodes = nodes;
                }
                nodes.putIfAbsent(step.nodeKey(),
                    new StepRef(plan.planSequence(), step.position(), step.intent(), step.nodeKey()));
            }
            index = pairs;
            return pairs;
        }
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
        history.put(plan.planSequence(), new PublishedPlan(plan));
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
        PublishedPlan published = history.get(planSequence);
        return published == null ? null : published.plan;
    }

    public List<TickPlan> recent() {
        List<TickPlan> plans = new ArrayList<>(history.size());
        for (PublishedPlan published : history.values()) {
            plans.add(published.plan);
        }
        return plans;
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

    /** Resolves the per-node map for one exact plan, lifecycle, world and domain in a single call. */
    public Map<String, StepRef> resolveDomainMap(long planSequence, long lifecycle, String worldId,
                                                 String domainId) {
        PublishedPlan plan = lifecycle == this.lifecycle ? history.get(planSequence) : null;
        return plan == null ? null : plan.domainMap(new Pair(worldId, domainId));
    }

    /** Resolves the order of one commit in the exact plan and lifecycle a reporter names. A plan that
     * fell out of the bounded history, a lifecycle the store has left and a key the plan does not carry
     * all answer nothing: this path never falls back to the newest plan that reused the key. */
    public StepRef resolveIn(long planSequence, long lifecycle, String worldId, String domainId,
                             String nodeKey) {
        PublishedPlan plan = lifecycle == this.lifecycle ? history.get(planSequence) : null;
        return plan == null ? null : plan.resolve(new Pair(worldId, domainId), nodeKey);
    }

    /** The commit order of the exact plan and lifecycle a seal names, as an immutable copy; a plan
     * that fell out of the bounded history and a lifecycle the store has left both answer null, and
     * this path never falls back to the newest plan that reused the sequence. */
    public List<TickPlan.CommitStep> orderIn(long planSequence, long lifecycle) {
        TickPlan plan = lifecycle == this.lifecycle ? planOf(planSequence) : null;
        return plan == null ? null : List.copyOf(plan.commitOrder());
    }

    /** Resolves the order of one commit by the key its job declared, newest plan first. */
    public StepRef resolve(String worldId, String domainId, String nodeKey) {
        Pair pair = new Pair(worldId, domainId);
        for (PublishedPlan plan : history.reversed().values()) {
            StepRef step = plan.resolve(pair, nodeKey);
            if (step != null) {
                return step;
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
