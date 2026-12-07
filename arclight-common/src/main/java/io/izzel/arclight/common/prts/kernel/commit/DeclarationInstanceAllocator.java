/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.commit;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The one source of the instance numbers a freeze seals: each declaration carrying its artefact and
 * naming a live world gets a positive number in plan order, the counter only moves forward, and no
 * number is handed out twice. A number is not an identity across runs; the mapping the declaration
 * sealed identifies the line, and the freeze point hands this source out to no one. */
public final class DeclarationInstanceAllocator {

    private long minted;

    /** Takes the next number of the same counter the declarations are numbered from; a taken number
     * is spent whatever happens next. */
    public synchronized long mintOne() {
        return ++minted;
    }

    /** Read-only view of commit-order placements so callers avoid allocating intermediate records. */
    public interface PlaceView {
        int size();
        String worldId(int index);
        String domainId(int index);
        String nodeKey(int index);
        int position(int index);
    }

    /** Mints instance numbers and seals declarations directly from a placement view, avoiding
     * intermediate Assignment allocations on the aligned fast path. */
    public synchronized FrozenDeclarations.Sealed mintAndSeal(
            FrozenDeclarations.FreezeKey freeze, long planSequence,
            List<FrozenDeclarations.Candidate> candidates, PlaceView places) {
        if (freeze == null || !freeze.declared()) {
            return new FrozenDeclarations.Sealed(null, "declaration-freeze-missing");
        }
        if (candidates != null && places != null) {
            int cLen = candidates.size();
            int pLen = places.size();
            if (cLen > 0 && cLen == pLen) {
                FrozenDeclarations.Candidate first = candidates.get(0);
                if (first != null) {
                    String commonWorld = first.worldId();
                    String commonDomain = first.domainId();
                    boolean directAligned = true;
                    String prevKey = null;
                    for (int p = 0; p < pLen; p++) {
                        FrozenDeclarations.Candidate c = candidates.get(p);
                        if (c == null || places.position(p) != p
                            || (c.worldId() != commonWorld && !commonWorld.equals(c.worldId()))
                            || (c.domainId() != commonDomain && !commonDomain.equals(c.domainId()))
                            || (places.worldId(p) != commonWorld && !commonWorld.equals(places.worldId(p)))
                            || (places.domainId(p) != commonDomain && !commonDomain.equals(places.domainId(p)))) {
                            directAligned = false;
                            break;
                        }
                        String nk = places.nodeKey(p);
                        if (nk == null || (c.nodeKey() != nk && !c.nodeKey().equals(nk))
                            || (prevKey != null && prevKey.compareTo(nk) >= 0)
                            || !c.artefactDeclared() || !CommitLog.liveWorldEpoch(c.worldEpoch())
                            || (c.kind() == FrozenDeclarations.TargetKind.ENTITY
                                && !c.targetStatus().startsWith(FrozenDeclarations.ENTITY_STATE_PREFIX))) {
                            directAligned = false;
                            break;
                        }
                        prevKey = nk;
                    }
                    if (directAligned) {
                        FrozenDeclarations.Entry[] entries = new FrozenDeclarations.Entry[pLen];
                        long base = minted;
                        minted = base + pLen;
                        for (int p = 0; p < pLen; p++) {
                            FrozenDeclarations.Candidate c = candidates.get(p);
                            FrozenDeclarations.Seat seat = new FrozenDeclarations.Seat(commonWorld,
                                commonDomain, planSequence, p);
                            entries[p] = new FrozenDeclarations.Entry(seat, c.nodeKey(), p + 1,
                                c.chunk().packedPos(), c.targetStatus(), base + p + 1L,
                                c.worldEpoch(), c.kind());
                        }
                        return new FrozenDeclarations.Sealed(
                            FrozenDeclarations.sealedContiguous(freeze, planSequence, commonWorld,
                                commonDomain, entries),
                            "");
                    }
                }
            }
        }
        int pLen = places == null ? 0 : places.size();
        List<FrozenDeclarations.Assignment> materialized = new ArrayList<>(pLen);
        for (int p = 0; p < pLen; p++) {
            materialized.add(new FrozenDeclarations.Assignment(places.worldId(p),
                places.domainId(p), places.nodeKey(p), places.position(p)));
        }
        return mintAndSeal(freeze, planSequence, candidates, materialized);
    }

    /** Mints instance numbers and seals declarations in a single hash pass for the common
     * single-pair contiguous plan shape, falling back to the two-step path on any edge case. */
    public synchronized FrozenDeclarations.Sealed mintAndSeal(
            FrozenDeclarations.FreezeKey freeze, long planSequence,
            List<FrozenDeclarations.Candidate> candidates,
            List<FrozenDeclarations.Assignment> places) {
        if (freeze == null || !freeze.declared()) {
            return new FrozenDeclarations.Sealed(null, "declaration-freeze-missing");
        }
        if (candidates == null || candidates.isEmpty() || places == null || places.isEmpty()) {
            return FrozenDeclarations.seal(freeze, planSequence, mint(candidates, places), places);
        }
        int cLen = candidates.size();
        int pLen = places.size();
        String commonWorld = null;
        String commonDomain = null;
        for (int i = 0; i < cLen; i++) {
            FrozenDeclarations.Candidate c = candidates.get(i);
            if (c == null) {
                continue;
            }
            if (commonWorld == null) {
                commonWorld = c.worldId();
                commonDomain = c.domainId();
            } else if (!commonWorld.equals(c.worldId()) || !commonDomain.equals(c.domainId())) {
                return FrozenDeclarations.seal(freeze, planSequence, mint(candidates, places), places);
            }
        }
        if (commonWorld == null) {
            return FrozenDeclarations.seal(freeze, planSequence, mint(candidates, places), places);
        }
        // Fast O(N) direct-aligned path when candidates arrive pre-sorted in commit-order sequence:
        // verifies strict key monotonicity (proving uniqueness) with zero hash-map allocation.
        if (cLen == pLen) {
            boolean directAligned = true;
            String prevKey = null;
            for (int p = 0; p < pLen; p++) {
                FrozenDeclarations.Candidate c = candidates.get(p);
                FrozenDeclarations.Assignment place = places.get(p);
                if (c == null || place == null || place.position() != p
                    || !commonWorld.equals(place.worldId())
                    || !commonDomain.equals(place.domainId())) {
                    directAligned = false;
                    break;
                }
                String nk = place.nodeKey();
                if ((c.nodeKey() != nk && !c.nodeKey().equals(nk))
                    || (prevKey != null && prevKey.compareTo(nk) >= 0)
                    || !c.artefactDeclared() || !CommitLog.liveWorldEpoch(c.worldEpoch())
                    || (c.kind() == FrozenDeclarations.TargetKind.ENTITY
                        && !c.targetStatus().startsWith(FrozenDeclarations.ENTITY_STATE_PREFIX))) {
                    directAligned = false;
                    break;
                }
                prevKey = nk;
            }
            if (directAligned) {
                FrozenDeclarations.Entry[] entries = new FrozenDeclarations.Entry[pLen];
                for (int p = 0; p < pLen; p++) {
                    FrozenDeclarations.Candidate c = candidates.get(p);
                    long num = ++minted;
                    FrozenDeclarations.Seat seat = new FrozenDeclarations.Seat(commonWorld,
                        commonDomain, planSequence, p);
                    entries[p] = new FrozenDeclarations.Entry(seat, c.nodeKey(), p + 1,
                        c.chunk().packedPos(), c.targetStatus(), num, c.worldEpoch(), c.kind());
                }
                return new FrozenDeclarations.Sealed(
                    FrozenDeclarations.sealedContiguous(freeze, planSequence, commonWorld,
                        commonDomain, entries),
                    "");
            }
        }
        it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap<String, FrozenDeclarations.Candidate> byKey =
            new it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap<>(Math.max(16, cLen));
        for (int i = 0; i < cLen; i++) {
            FrozenDeclarations.Candidate c = candidates.get(i);
            if (c == null) {
                continue;
            }
            if (byKey.putIfAbsent(c.nodeKey(), c) != null) {
                return FrozenDeclarations.seal(freeze, planSequence, mint(candidates, places), places);
            }
        }
        FrozenDeclarations.Candidate[] matched = new FrozenDeclarations.Candidate[pLen];
        String prevNodeKey = null;
        for (int p = 0; p < pLen; p++) {
            FrozenDeclarations.Assignment place = places.get(p);
            if (place == null || place.position() != p
                || !commonWorld.equals(place.worldId())
                || !commonDomain.equals(place.domainId())) {
                return FrozenDeclarations.seal(freeze, planSequence, mint(candidates, places), places);
            }
            String nodeKey = place.nodeKey();
            if (prevNodeKey != null && prevNodeKey.compareTo(nodeKey) >= 0) {
                return FrozenDeclarations.seal(freeze, planSequence, mint(candidates, places), places);
            }
            prevNodeKey = nodeKey;
            FrozenDeclarations.Candidate c = byKey.get(nodeKey);
            if (c == null || !c.artefactDeclared() || !CommitLog.liveWorldEpoch(c.worldEpoch())
                || (c.kind() == FrozenDeclarations.TargetKind.ENTITY
                    && !c.targetStatus().startsWith(FrozenDeclarations.ENTITY_STATE_PREFIX))) {
                return FrozenDeclarations.seal(freeze, planSequence, mint(candidates, places), places);
            }
            matched[p] = c;
        }
        FrozenDeclarations.Entry[] entries = new FrozenDeclarations.Entry[pLen];
        for (int p = 0; p < pLen; p++) {
            FrozenDeclarations.Candidate c = matched[p];
            long num = ++minted;
            FrozenDeclarations.Seat seat = new FrozenDeclarations.Seat(commonWorld, commonDomain,
                planSequence, p);
            entries[p] = new FrozenDeclarations.Entry(seat, c.nodeKey(), p + 1,
                c.chunk().packedPos(), c.targetStatus(), num, c.worldEpoch(), c.kind());
        }
        return new FrozenDeclarations.Sealed(
            FrozenDeclarations.sealedContiguous(freeze, planSequence, commonWorld, commonDomain, entries),
            "");
    }

    /** Copies the declarations with the next numbers of this source, joined to the places the plan
     * gave them. A declaration the plan gave no place, one that carries no artefact, or one whose
     * world generation is not live is copied unchanged: nothing to number means nothing is spent. */
    public List<FrozenDeclarations.Candidate> mint(List<FrozenDeclarations.Candidate> candidates,
                                                   List<FrozenDeclarations.Assignment> places) {
        List<FrozenDeclarations.Candidate> declared = candidates == null ? List.of() : candidates;
        if (declared.isEmpty()) {
            return List.of();
        }
        int count = declared.size();
        String commonWorld = null;
        String commonDomain = null;
        boolean singlePair = true;
        for (int index = 0; index < count; index++) {
            FrozenDeclarations.Candidate candidate = declared.get(index);
            if (candidate == null) {
                continue;
            }
            if (commonWorld == null) {
                commonWorld = candidate.worldId();
                commonDomain = candidate.domainId();
            } else if (!commonWorld.equals(candidate.worldId())
                || !commonDomain.equals(candidate.domainId())) {
                singlePair = false;
                break;
            }
        }
        long[] numbers = new long[count];
        List<FrozenDeclarations.Assignment> ordered = places == null ? List.of() : places;
        if (singlePair && commonWorld != null) {
            it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap<String> atKey =
                new it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap<>(Math.max(16, count * 2));
            atKey.defaultReturnValue(-1);
            for (int index = 0; index < count; index++) {
                FrozenDeclarations.Candidate candidate = declared.get(index);
                if (candidate != null) {
                    atKey.putIfAbsent(candidate.nodeKey(), index);
                }
            }
            for (int p = 0, pLen = ordered.size(); p < pLen; p++) {
                FrozenDeclarations.Assignment place = ordered.get(p);
                if (place == null || !commonWorld.equals(place.worldId())
                    || !commonDomain.equals(place.domainId())) {
                    continue;
                }
                int idx = atKey.getInt(place.nodeKey());
                if (idx < 0) {
                    continue;
                }
                FrozenDeclarations.Candidate candidate = declared.get(idx);
                if (numbers[idx] != 0L || !candidate.artefactDeclared()
                    || !CommitLog.liveWorldEpoch(candidate.worldEpoch())) {
                    continue;
                }
                numbers[idx] = ++minted;
            }
        } else {
            Map<FrozenDeclarations.NodeKey, Integer> at =
                new java.util.HashMap<>(Math.max(16, count * 2));
            for (int index = 0; index < count; index++) {
                FrozenDeclarations.Candidate candidate = declared.get(index);
                if (candidate != null) {
                    at.putIfAbsent(nodeOf(candidate), index);
                }
            }
            for (FrozenDeclarations.Assignment place : ordered) {
                if (place == null) {
                    continue;
                }
                Integer index = at.get(new FrozenDeclarations.NodeKey(place.worldId(),
                    place.domainId(), place.nodeKey()));
                if (index == null) {
                    continue;
                }
                int idx = index;
                FrozenDeclarations.Candidate candidate = declared.get(idx);
                if (numbers[idx] != 0L || !candidate.artefactDeclared()
                    || !CommitLog.liveWorldEpoch(candidate.worldEpoch())) {
                    continue;
                }
                numbers[idx] = ++minted;
            }
        }
        List<FrozenDeclarations.Candidate> numbered = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            FrozenDeclarations.Candidate candidate = declared.get(index);
            long number = candidate == null ? 0L : numbers[index];
            numbered.add(number == 0L ? candidate : withInstance(candidate, number));
        }
        return numbered;
    }

    private static FrozenDeclarations.Candidate withInstance(FrozenDeclarations.Candidate candidate,
                                                             long number) {
        return new FrozenDeclarations.Candidate(candidate.worldId(), candidate.domainId(),
            candidate.nodeKey(), candidate.chunk(), candidate.targetStatus(), number,
            candidate.worldEpoch(), candidate.kind());
    }

    private static FrozenDeclarations.NodeKey nodeOf(FrozenDeclarations.Candidate candidate) {
        return new FrozenDeclarations.NodeKey(candidate.worldId(), candidate.domainId(),
            candidate.nodeKey());
    }
}
