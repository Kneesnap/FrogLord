package net.highwayfrogs.editor.games.sony.shared.utils;

import lombok.Getter;
import lombok.NonNull;
import net.highwayfrogs.editor.gui.extra.hash.FroggerHashUtil;
import net.highwayfrogs.editor.system.IntList;

import java.math.BigInteger;
import java.util.*;
import java.util.function.Consumer;

/**
 * Implements an efficient solution algorithm of generating all valid strings for given Msvc / PsyQ hash targets.
 *
 * 1) Generate hash bounds. This is used both to find all target hashes, and to speed up the graph generation.
 * 2) Generate all usable PsyQ hashes of the middle solutions.
 * 3) Build a graph / graph-like tree which contains paths from the start/end, which represents all solutions with valid MSVC hashes.
 * 4) For each valid PsyQ hash of a solution/middle solution, traverse the tree and ignore paths which have no solutions for the chosen PsyQ hash.
 *  - Every time the START node is reached in the graph, this represents a solution having been found, with the path between START/END being the path.
 *
 * Created by Kneesnap on 12/7/2026.
 */
final class SCMsvcHashSearch {
    private final HashBounds bounds;
    private final List<Map<Integer, Node>> cachedNodes = new ArrayList<>();
    private final Node root; // The rootNode is the targetHash. Linked nodes are for each character choice, as well as the previous hash(es) which the character is applied to.
    // The power of this graph is that it stores unique hash states, NOT character prefix/suffixes.
    // Eg: MSVC prefix hash 100 + "ab" -> 2141, and so does 100 + "_j" -> 2141.
    // Both ab and _j share the same start + end states.

    private static final long MODULUS = 1L << 32;
    private static final long MASK = MODULUS - 1;
    private static final Node EMPTY = new Node(BigInteger.ZERO, new ArrayList<>());
    private static final Node START = new Node(BigInteger.ONE, new ArrayList<>());

    SCMsvcHashSearch(HashBounds bounds, int targetHash) {
        this.bounds = bounds;
        for (int i = 0; i <= getSolutionLength(); i++)
            this.cachedNodes.add(new HashMap<>());

        // Build the graph.
        this.root = getOrCreateNode(getSolutionLength(), targetHash);
    }

    private Node getOrCreateNode(int depth, int hash) {
        if (!this.bounds.contains(depth, hash))
            return EMPTY; // This check right here does the serious heavy lifting for early elimination of paths with no way to reach the start hash prefix.

        // The only nodes which are created are ones which connect the targetHash node (root) to the starting hash node. (START)
        // This is because when depth == 0, either START is the node which gets returned.
        // If EMPTY is returned, then no edge will be created in the parent node.
        // If there is at least one non-EMPTY node, then the parent node will be created. Otherwise, the node will not be created, and EMPTY will be returned.
        // Therefore, as long as building the graph is efficient, this ensures there is no possible way for a node/edge to be in the graph unless it is part of a valid MSVC hash solution.
        if (depth == 0)
            return hash == this.bounds.msvcPrefixHash ? START : EMPTY;

        // By making only one node per unique hash, we significantly reduce the complexity of the tree, and the task of recursion through it.
        Map<Integer, Node> level = this.cachedNodes.get(depth);
        Node cachedNode = level.get(hash);
        if (cachedNode != null)
            return cachedNode; // Node already built.

        CharacterSet characterSet = this.bounds.characterSet;
        char[] availableCharacters = characterSet.getAvailableCharacters();
        char minimumCharacter = characterSet.getMinimumCharacter();

        // Recursively build nodes. (Root node = targetHash, leaf node = msvcPrefixHash/START)
        BigInteger psyqHashSums = BigInteger.ZERO;
        List<Edge> edges = new ArrayList<>();
        int[] predecessorHashes = new int[5];
        for (int i = 0; i < availableCharacters.length; i++) {
            char character = availableCharacters[i];
            int count = FroggerHashUtil.getPreviousFullMsvcHashes(hash, character, predecessorHashes);
            // Most characters will fail/have a count of zero, as 70% of hashes have 0 previous hashes.
            // Also, almost EVERY msvc hash can be found multiple ways. So tracking each as a single node will save significant compute time.

            for (int j = 0; j < count; j++) {
                Node previous = getOrCreateNode(depth - 1, predecessorHashes[j]);
                if (previous == EMPTY)
                    continue; // Discard any edge which can't reach the starting hash.

                int psyqHashNum = character - minimumCharacter;
                edges.add(new Edge(character, psyqHashNum, previous));

                // Shifting left is equivalent to summing psyqHashNum to all the existing valid psyq hash sums, as their bit index is the value.
                psyqHashSums = psyqHashSums.or(previous.validPsyqHashSums.shiftLeft(psyqHashNum));
            }
        }

        Node node = psyqHashSums.signum() == 0 ? EMPTY : new Node(psyqHashSums, edges);
        level.put(hash, node);
        return node;
    }

    private int getSolutionLength() {
        return this.bounds.middleStringLength;
    }

    /**
     * Finds all solutions matching the provided PsyQ hashes, and passes them to the visitor callback.
     */
    public void forEachSolution(String prefix, SCMsvcHashReverser.MsvcHashTarget[] hashTargets, int targetFullMsvcHash, Consumer<String> callback) {
        if (prefix == null || prefix.isEmpty() || hashTargets == null || hashTargets.length == 0)
            return;
        if (!SCMsvcHashReverser.doesMsvcHashMatchTargets(targetFullMsvcHash, hashTargets))
            return;

        BitSet allowedMiddlePsyqHashes = SCMsvcHashSearch.calculateAllowedMiddlePsyqHashes(prefix, hashTargets);
        forEachSolution(allowedMiddlePsyqHashes, callback);
    }

    /**
     * Finds all solutions matching the provided PsyQ hashes, and passes them to the visitor callback.
     * @param allowedMiddlePsyqHashes the hashes
     */
    void forEachSolution(BitSet allowedMiddlePsyqHashes, Consumer<String> callback) {
        Objects.requireNonNull(allowedMiddlePsyqHashes, "allowedMiddlePsyqHashes");
        Objects.requireNonNull(callback, "callback");

        int length = getSolutionLength();

        char[] text = new char[length];
        char minimumCharacter = this.bounds.characterSet.getMinimumCharacter();

        int base = (int) (((long) length * (minimumCharacter + 1)) % FroggerHashUtil.PSYQ_LINKER_HASH_TABLE_SIZE); // the validPsyqHashSums do not factor in the minimumChar base, so we counteract that here.

        // This loop checks all full PsyQ hashes which lead to a solution (including ones > 512), as , and if they are deemed allowed, then
        // Such a test assumes the tree will only ever contain nodes & edges which connect the prefix/target hashes together.
        // This is a valid assumption as described in getOrCreateNode()
        for (int psyqHashSum = 0; psyqHashSum < this.root.validPsyqHashSums.bitLength(); psyqHashSum++)
            if (this.root.validPsyqHashSums.testBit(psyqHashSum) && allowedMiddlePsyqHashes.get((base + psyqHashSum) % FroggerHashUtil.PSYQ_LINKER_HASH_TABLE_SIZE))
                findSolutionsRecursively(this.root, length, psyqHashSum, text, callback);
    }

    private static void findSolutionsRecursively(Node node, int depth, int remainingPsyqHashNum, char[] text, Consumer<String> callback) {
        if (depth == 0) { // All nodes at depth 0 are START, marking a solution being found.
            callback.accept(new String(text));
            return;
        }

        for (int i = 0; i < node.edges.size(); i++) {
            Edge edge = node.edges.get(i);

            int nextRemainingPsyqHashNum = remainingPsyqHashNum - edge.psyqHashNum;
            if (nextRemainingPsyqHashNum < 0 || !edge.previous.validPsyqHashSums.testBit(nextRemainingPsyqHashNum))
                continue; // The graph contains all MSVC hash solutions, and this check skips all solutions which do not have a valid PsyQ hash.

            text[depth - 1] = edge.character;
            findSolutionsRecursively(edge.previous, depth - 1, nextRemainingPsyqHashNum, text, callback);
        }
    }

    /**
     * Calculates the allowed middle PsyQ hashes for a given prefix/target scenario.
     * @param prefix the prefix to use
     * @param hashTargets the hash target specifications
     * @return allowedMiddlePsyqHashes
     */
    public static BitSet calculateAllowedMiddlePsyqHashes(String prefix, SCMsvcHashReverser.MsvcHashTarget[] hashTargets) {
        BitSet allowedMiddlePsyqHashes = new BitSet(FroggerHashUtil.PSYQ_LINKER_HASH_TABLE_SIZE);
        allowedMiddlePsyqHashes.set(0, FroggerHashUtil.PSYQ_LINKER_HASH_TABLE_SIZE); // All bits marked as one.
        int prefixPsyq = FroggerHashUtil.getPsyQLinkerHash(prefix);

        for (int i = 0; i < hashTargets.length; i++) {
            SCMsvcHashReverser.MsvcHashTarget target = hashTargets[i];
            int fixedPsyq = FroggerHashUtil.getPsyQLinkerHash(target.getSuffix(), prefixPsyq);

            // If even just a single hash target is unable to use a particular PsyQ hash, then that hash isn't going to be a valid solution.
            for (int residue = allowedMiddlePsyqHashes.nextSetBit(0); residue >= 0; residue = allowedMiddlePsyqHashes.nextSetBit(residue + 1))
                if (!target.getPsyqRange().isInRange((fixedPsyq + residue) % FroggerHashUtil.PSYQ_LINKER_HASH_TABLE_SIZE))
                    allowedMiddlePsyqHashes.clear(residue);

            // If there was a single hash target with no valid solution, then there are no solutions at all.
            if (allowedMiddlePsyqHashes.isEmpty())
                return allowedMiddlePsyqHashes;
        }

        return allowedMiddlePsyqHashes;
    }

    private static final class Node {
        // Conceptualize this as a BitArray. We just store it as a BigInteger for easy cloning/modification into child nodes.
        // Each bit represents a true/false state, whether that bit's index is a valid PsyQ hash which can be used to reach this node from the prefixHash.
        // Technically it's a little bit more complex, since we actually track 'character excess' (character - minimumCharacter) instead of the raw sums.
        // However, the principle is the same.
        private final BigInteger validPsyqHashSums;
        private final List<Edge> edges;

        private Node(BigInteger validPsyqHashSums, List<Edge> edges) {
            this.validPsyqHashSums = validPsyqHashSums;
            this.edges = edges;
        }
    }

    private static final class Edge {
        private final char character;
        private final int psyqHashNum; // this.psyqHashNum = (this.character - minimumCharacter)
        private final Node previous;

        private Edge(char character, int psyqHashNum, Node previous) {
            this.character = character;
            this.psyqHashNum = psyqHashNum;
            this.previous = previous;
        }
    }

    /** Conservative forward intervals. Every intermediate wrap is split before reduction. */
    public static final class HashBounds {
        private final int msvcPrefixHash;
        private final int middleStringLength;
        private final CharacterSet characterSet;
        private final List<List<Interval>> levels = new ArrayList<>();

        public HashBounds(int msvcPrefixHash, int middleStringLength, CharacterSet characterSet) {
            this.msvcPrefixHash = msvcPrefixHash;
            this.middleStringLength = middleStringLength;
            this.characterSet = characterSet;
            buildIntervals();
        }

        private void buildIntervals() {
            List<Interval> initial = new ArrayList<>();

            // Setup first level.
            initial.add(new Interval(this.msvcPrefixHash & MASK, msvcPrefixHash & MASK));
            this.levels.add(initial);

            // Calculate ranges for each level.
            char minChar = this.characterSet.getMinimumCharacter();
            char maxChar = this.characterSet.getMaximumCharacter();
            for (int depth = 1; depth <= middleStringLength; depth++) {
                List<Interval> intervals = new ArrayList<>();
                for (Interval interval : this.levels.get(depth - 1)) {
                    // The following does a single step iteration of the MSVC hash.
                    // However, because we want to keep the bits >= bit 32, we can't call the FroggerHashUtil function.
                    long low = (interval.minimumMsvcHash << FroggerHashUtil.MSVC_SHIFT_LEFT) + (interval.minimumMsvcHash >>> FroggerHashUtil.MSVC_SHIFT_RIGHT) + minChar;
                    long high = (interval.maximumMsvcHash << FroggerHashUtil.MSVC_SHIFT_LEFT) + (interval.maximumMsvcHash >>> FroggerHashUtil.MSVC_SHIFT_RIGHT) + maxChar;
                    for (long k = low / MODULUS; k <= high / MODULUS; k++)
                        intervals.add(new Interval(Math.max(low, k * MODULUS) - k * MODULUS,
                                Math.min(high, (k + 1) * MODULUS - 1) - k * MODULUS));
                }
                intervals.sort(Comparator.comparingLong(interval -> interval.minimumMsvcHash));

                // Condense overlapping/adjacent intervals.
                List<Interval> merged = new ArrayList<>();
                Interval previous = null;
                for (Interval interval : intervals) {
                    if (previous != null && interval.minimumMsvcHash <= previous.maximumMsvcHash + 1) { // Merge the previous
                        merged.set(merged.size() - 1, new Interval(previous.minimumMsvcHash, Math.max(previous.maximumMsvcHash, interval.maximumMsvcHash)));
                    } else {
                        merged.add(interval);
                    }

                    previous = interval;
                }
                this.levels.add(merged);
            }
        }

        /**
         * Calculates all full target 32-bit MSVC hashes which could be valid for the given hash targets.
         * @param targets the targets to calculate the hashes for
         * @return fullMsvcHashes
         */
        public IntList calculateFullMsvcHashes(SCMsvcHashReverser.MsvcHashTarget[] targets) {
            IntList hashes = new IntList(16);

            List<Interval> finalIntervals = this.levels.get(this.levels.size() - 1);
            for (int i = 0; i < finalIntervals.size(); i++) {
                Interval interval = finalIntervals.get(i);
                for (long hash = interval.minimumMsvcHash; hash <= interval.maximumMsvcHash; hash++)
                    if (SCMsvcHashReverser.doesMsvcHashMatchTargets((int) hash, targets))
                        hashes.add((int) hash);
            }

            return hashes;
        }

        boolean contains(int depth, int hash) {
            long unsigned = hash & MASK;
            List<Interval> intervals = this.levels.get(depth);
            for (int i = 0; i < intervals.size(); i++) {
                Interval interval = intervals.get(i);
                if (unsigned >= interval.minimumMsvcHash && unsigned <= interval.maximumMsvcHash)
                    return true;
            }

            return false;
        }
    }

    // An interval is an inclusive range of unsigned hash values which might be reachable after some number of middle characters.
    // Not every single value in the range is guaranteed to be reachable.
    // The first range will be an Interval with a matching min/max, representing the interval for the known prefix hash (hence why it has no range).
    private static final class Interval {
        private final long minimumMsvcHash;
        private final long maximumMsvcHash;

        private Interval(long minimumMsvcHash, long maximumMsvcHash) {
            this.minimumMsvcHash = minimumMsvcHash;
            this.maximumMsvcHash = maximumMsvcHash;
        }
    }

    @Getter
    public static class CharacterSet {
        @NonNull
        private final char[] availableCharacters;

        protected CharacterSet(@NonNull char[] availableCharacters) {
            if (availableCharacters == null || availableCharacters.length == 0)
                throw new IllegalArgumentException("At least one character is required.");

            this.availableCharacters = sortAndDeduplicate(availableCharacters);
        }

        /**
         * Gets the minimum available character.
         */
        public char getMinimumCharacter() {
            return this.availableCharacters[0];
        }

        /**
         * Gets the maximum available character.
         */
        public char getMaximumCharacter() {
            return this.availableCharacters[this.availableCharacters.length - 1];
        }

        private static char[] sortAndDeduplicate(char[] input) {
            char[] sorted = Arrays.copyOf(input, input.length);
            Arrays.sort(sorted);
            int distinctCount = 0;
            for (char character : sorted)
                if (distinctCount == 0 || sorted[distinctCount - 1] != character)
                    sorted[distinctCount++] = character;
            return Arrays.copyOf(sorted, distinctCount);
        }
    }
}