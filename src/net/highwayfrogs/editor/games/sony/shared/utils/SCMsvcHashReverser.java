package net.highwayfrogs.editor.games.sony.shared.utils;

import lombok.Getter;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import net.highwayfrogs.editor.games.konami.greatquest.GreatQuestHashReverser;
import net.highwayfrogs.editor.games.sony.shared.utils.SCMsvcHashSearch.CharacterSet;
import net.highwayfrogs.editor.gui.extra.hash.*;
import net.highwayfrogs.editor.gui.extra.hash.HashRange.HashRangeType;
import net.highwayfrogs.editor.system.IntList;
import net.highwayfrogs.editor.utils.NumberUtils;
import net.highwayfrogs.editor.utils.objects.IndexBitArray;

import java.io.File;
import java.util.*;

/**
 * Allows solving/reversing MSVC hashes (combined with PsyQ hashes) back to a string form.
 * Further documentation explaining how this works will come separately as part of markdown at a later date, due to the complexity of this process.
 * Created by Kneesnap on 7/17/2025.
 */
public class SCMsvcHashReverser {
    private static final char[] DEFAULT_ALLOWED_CHARACTERS = PermutationStringGenerator.ALLOWED_CHARACTERS_ALPHABET;

    @Getter
    @RequiredArgsConstructor
    public static class MsvcHashTarget {
        @NonNull private final String suffix;
        @NonNull private final HashRange psyqRange;
        @NonNull private final HashRange msvcRange;

        /**
         * Parses an MSVC hash target.
         * @param input the input string to parse
         * @return msvcHashTarget
         */
        public static MsvcHashTarget parseHashTarget(String input) {
            String[] split = input.split(":");
            if (split.length != 3)
                throw new IllegalArgumentException("Cannot parse '" + input + "' as a hash target!");

            String suffix = split[0];
            HashRange psyqRange = HashRange.parseRange(split[1], HashRangeType.PSYQ);
            HashRange msvcRange = HashRange.parseRange(split[2], HashRangeType.MSVC);
            return new MsvcHashTarget(suffix, psyqRange, msvcRange);
        }

        /**
         * Parses an array of MSVC hash targets.
         * @param input the input string to parse
         * @return msvcHashTarget
         */
        public static MsvcHashTarget[] parseHashTargets(String input) {
            String[] split = input.split(",");
            MsvcHashTarget[] hashTargets = new MsvcHashTarget[split.length];
            for (int i = 0; i < split.length; i++)
                hashTargets[i] = parseHashTarget(split[i]);

            return hashTargets;
        }
    }

    @Getter
    @RequiredArgsConstructor
    private static class AutomatedTestEntry {
        private final String prefix;
        private final String substringLengthRange;
        private final String hashTargetText;
    }

    @SuppressWarnings("InfiniteLoopStatement")
    public static void main(String[] args) {
        Set<String> dictionarySet = new HashSet<>(getDefaultDictionaryStringGenerator().getAllLoadedWords());
        CharacterSet characterSet = new CharacterSet(DEFAULT_ALLOWED_CHARACTERS);

        Scanner scanner = new Scanner(System.in);
        List<AutomatedTestEntry> automatedTests = new ArrayList<>();
        //automatedTests.add(new AutomatedTestEntry("im_swp_", "6", "1:440:721"));
        //automatedTests.add(new AutomatedTestEntry("im_swp_", "8", ":59:427")); // deadtree.
        //automatedTests.add(new AutomatedTestEntry("im_swp_", "8", "1:122:954")); // oil_line
        //automatedTests.add(new AutomatedTestEntry("im_swp_oil_", "8", "1:29:113")); // lineblob
        automatedTests.add(new AutomatedTestEntry("im_swp_", "8", ":68:471")); // Flume waterfall thingy.
        // TODO: automatedTests.add(new AutomatedTestEntry("im_swp_", "11", ":383:354")); // pelicanbill.
        //automatedTests.add(new AutomatedTestEntry("im_swp_", "12", ":508:960")); // waste_barrel
        // TODO: automatedTests.add(new AutomatedTestEntry("im_swp_", "11-12", ":389:487-488,2:440:721"));

        while (true) {
            String prefix;
            String substringLengthRangeStr;
            String hashTargetText;

            if (automatedTests.isEmpty()) {
                System.out.print("Please enter the prefix. Example 'im_sub_': ");
                prefix = scanner.nextLine();
                System.out.print("Please enter the length of the substrings to generate. ");
                substringLengthRangeStr = scanner.nextLine();
                System.out.println("Please enter a comma-separated list of entries of the form 'suffix:psyqHashRange:msvcHashRange': ");
                hashTargetText = scanner.nextLine();
            } else {
                AutomatedTestEntry testEntry = automatedTests.remove(0);
                System.out.println("Prefix: " + (prefix = testEntry.getPrefix()));
                System.out.println("Length Range: " + (substringLengthRangeStr = testEntry.getSubstringLengthRange()));
                System.out.println("Hash Targets: " + (hashTargetText = testEntry.getHashTargetText()));
            }

            HashRange substringLengthRange = HashRange.parseRange(substringLengthRangeStr, HashRangeType.PSYQ);
            MsvcHashTarget[] hashTargets = parseHashTargets(hashTargetText);

            int tempLength = -1;
            while ((tempLength = substringLengthRange.getNextValue(tempLength)) > 0) {
                SCMsvcHashSearch.HashBounds hashBounds = new SCMsvcHashSearch.HashBounds(FroggerHashUtil.getMsvcC1FullHash(prefix), tempLength, characterSet);
                long calculateHashStartTime = System.currentTimeMillis();
                IntList fullHashes = hashBounds.calculateFullMsvcHashes(hashTargets);
                long calculateHashEndTime = System.currentTimeMillis();

                if (fullHashes != null && fullHashes.size() > 0) {
                    System.out.println();
                    int oldFullHashCount = fullHashes.size();
                    System.out.println("Found " + oldFullHashCount + " MSVC 32-bit hash" + (oldFullHashCount == 1 ? "" : "es") + " for substring length " + tempLength + " in " + (calculateHashEndTime - calculateHashStartTime) + " ms.");

                    long fullGenerationTimeStart = System.currentTimeMillis();
                    long resultCount = 0;
                    for (int i = 0; i < fullHashes.size(); i++) {
                        int fullHash = fullHashes.get(i);

                        long generationTimeStart = System.currentTimeMillis();

                        List<String> substrings = findSolutions(prefix, hashBounds, hashTargets, fullHash, dictionarySet);

                        long generationTimeEnd = System.currentTimeMillis();
                        if (substrings.size() > 0) {
                            // TODO: substrings = sortResultsForDisplay(prefix, substrings, dictionarySet);
                            System.out.println();
                            System.out.println("- Hash: " + fullHash + "/" + NumberUtils.to0PrefixedHexString(fullHash) + " (Found " + substrings.size() + " results in " + (generationTimeEnd - generationTimeStart) + " ms) [" + (i + 1) + "/" + fullHashes.size() + "]:");
                            for (int j = 0; j < Math.min(25, substrings.size()); j++)
                                System.out.println("  - " + prefix + substrings.get(j) + " (" + substrings.get(j) + ")");
                            resultCount += substrings.size();
                        } else {
                            if (generationTimeEnd - generationTimeStart >= 50)
                                System.out.println("- Finished Hash " + fullHash + "/" + NumberUtils.to0PrefixedHexString(fullHash) + " in " + (generationTimeEnd - generationTimeStart) + " ms [" + (i + 1) + "/" + fullHashes.size() + "].");
                        }
                    }
                    long fullGenerationTimeEnd = System.currentTimeMillis();
                    System.out.println();
                    System.out.println("Generation of " + resultCount + " hashes complete in " + (fullGenerationTimeEnd - fullGenerationTimeStart) + " ms.");
                }
            }
        }
    }

    /**
     * Test if the given 32-bit MSVC partial hash produces the correct final MSVC hash table key when combined with the given hash target suffixes.
     * If the answer is no/false, then the 32-bit partial MSVC hash isn't valid and can be skipped.
     * @param hash the 32-bit MSVC partial hash to test
     * @param targets the hash targets which the 32-bit hash must be capable of becoming via suffixes.
     * @return isMsvcHashValid
     */
    public static boolean doesMsvcHashMatchTargets(int hash, MsvcHashTarget[] targets) {
        for (int i = 0; i < targets.length; i++) {
            MsvcHashTarget target = targets[i];
            int fullMsvcHash = FroggerHashUtil.getMsvcC1FullHash(target.suffix, hash);
            int msvcHash = FroggerHashUtil.getMsvcC1HashTableKey(FroggerHashUtil.getMsvcC116BitHash(fullMsvcHash));
            if (!target.msvcRange.isInRange(msvcHash))
                return false;
        }

        return true;
    }

    /**
     * Generates every matching middle substring (solution) for a supplied full MSVC hash,
     * subject to the final display filter. The result order is unspecified.
     * @param prefix the prefix to put in front of all substrings (optional)
     * @param bounds the hash bounds
     * @param hashTargets the hash constraints, all of which must be true for a solution to be valid
     * @param targetFullMsvcHash the hash of prefix + middle (before any suffix)
     * @param dictionary the dictionary used by the final display filter
     * @return matching middle substrings without the fixed prefix or suffixes
     */
    public static List<String> findSolutions(String prefix, SCMsvcHashSearch.HashBounds bounds, MsvcHashTarget[] hashTargets, int targetFullMsvcHash, Set<String> dictionary) {
        List<String> results = new ArrayList<>();

        SCMsvcHashSearch search = new SCMsvcHashSearch(bounds, targetFullMsvcHash);
        search.forEachSolution(prefix, hashTargets, targetFullMsvcHash, solution -> {
            if (!shouldSubstringBeSkipped(prefix, solution, dictionary))
                results.add(solution);
        });

        return results;
    }

    /**
     * Sorts a list of resulting strings in a way which
     * @param prefix the prefix to put in front of all substrings (optional)
     * @param substrings the substrings to sort
     * @param dictionary the dictionary to check substrings against to prioritize them earlier in the list.
     * @return sortedSubstrings
     */
    @SuppressWarnings("ExtractMethodRecommender")
    public static List<String> sortResultsForDisplay(String prefix, List<String> substrings, Set<String> dictionary) {
        if (substrings == null)
            throw new NullPointerException("substrings");

        substrings.sort(GreatQuestHashReverser.HEURISTIC_COMPARISON);
        if (dictionary == null || dictionary.isEmpty())
            return substrings;

        // #1) Get just the part after the last underscore, since no word in the dictionary will be resolved if it has an underscore in it.
        String wordPrefix = null;
        if (prefix != null && prefix.length() > 0) {
            int lastUnderscoreIndex = prefix.lastIndexOf('_');
            if (lastUnderscoreIndex >= 0 && Character.isLetter(prefix.charAt(prefix.length() - 1)))
                wordPrefix = prefix.substring(lastUnderscoreIndex + 1);
        }

        List<String> newResults = new ArrayList<>(substrings.size());

        // #2) Add results found in the dictionary.
        IndexBitArray wordIndices = new IndexBitArray();
        for (int i = 0; i < substrings.size(); i++) {
            String result = substrings.get(i);
            if (dictionary.contains(result) || (wordPrefix != null && wordPrefix.length() > 0 && dictionary.contains(wordPrefix + result))) {
                wordIndices.setBit(i, true);
                newResults.add(result);
            }
        }

        // #3) Add results not found in the dictionary.
        for (int i = 0; i < substrings.size(); i++)
            if (!wordIndices.getBit(i))
                newResults.add(substrings.get(i));

        return newResults;
    }

    /**
     * Some substrings produce valid hashes, but aren't ever going to be a valid symbol name.
     * In this case, due to the number of collisions, we'd prefer to skip/hide them from the user.
     * This function determines if a substring (in combination with its prefix) creates a symbol name which should be skipped.
     * Criteria for returning true:
     *  - If two underscores are next to each other.
     *  - If the last digit in a sequence of digits is 2+ characters away from the end, and is not followed by an underscore.
     *  - Characters in the group [q, v, w, x, y, z] must not be followed by another character in that group.
     * @param prefix the substring prefix
     * @param substring  the substring to text
     * @return true if the substring should be hidden
     */
    public static boolean shouldSubstringBeSkipped(CharSequence prefix, String substring, Set<String> dictionary) {
        if (substring == null)
            throw new NullPointerException("substring");
        if (substring.length() == 0)
            return false;

        /*if (finalSubstring && !substring.contains("pipe") && !substring.contains("acid") && !substring.contains("yellow") && !substring.contains("slime") && !substring.contains("sludge") && !substring.contains("splat") && !substring.contains("splash") && !substring.contains("rust") && !substring.contains("slip") && !substring.contains("poison") && !substring.contains("squirt") && !substring.contains("liquid"))
            return true;*/

        if (substring.endsWith("_"))
            return true;

        if (substring.contains("__") || substring.startsWith("_")) {
            return true;
        }

        // Check all words appear valid.
        /*if (dictionary != null) {
            int lastUnderscoreIndex = -1;
            int nextUnderscoreIndex = substring.indexOf('_');
            while (true) {
                String word = nextUnderscoreIndex == -1 ? substring.substring(lastUnderscoreIndex + 1) : substring.substring(lastUnderscoreIndex + 1, nextUnderscoreIndex);
                if (!isValidWord(dictionary, word))
                    return true;

                if (nextUnderscoreIndex == -1)
                    break; // The last word has been tested, abort.

                lastUnderscoreIndex = nextUnderscoreIndex;
                nextUnderscoreIndex = substring.indexOf('_', nextUnderscoreIndex + 1);
            }
        }*/ // TODO: Enable later.

        return false;
    }

    private static boolean isValidWord(Set<String> dictionary, String word) {
        if (word.length() <= 2)
            return false;
        if (dictionary.contains(word))
            return true;

        // Test last word looks okay.
        char lastChar = word.charAt(word.length() - 1);
        if (word.length() >= 4 && (lastChar == 'a' || lastChar == 'b' || lastChar == 'c' || lastChar == 'd') && dictionary.contains(word.substring(0, word.length() - 1)))
            return true;

        // Split word into separate chunks to see if it is multiple words smooshed together. eg: 'deadtree'
        if (word.length() >= 8) {
            for (int splitIdx = 4; splitIdx < word.length() - 4; splitIdx++) { // TODO: 3, -3, 7 if I want to be generous. Probably should generate a full list to give to an AI.
                String word1 = word.substring(0, splitIdx);
                String word2 = word.substring(splitIdx);

                if (isValidWord(dictionary, word1) && isValidWord(dictionary, word2))
                    return true;
            }
        }

        return false;
    }

    private static DictionaryStringGenerator getDefaultDictionaryStringGenerator() {
        DictionaryStringGenerator dictionaryGenerator = new DictionaryStringGenerator();
        File dictionaryFile = new File("dictionary.txt");
        dictionaryGenerator.loadDictionaryFromFile(null, dictionaryFile);
        return dictionaryGenerator;
    }

    //------------------------------------------------------------------------------------------------
    // TESTING CODE
    //------------------------------------------------------------------------------------------------

    @SuppressWarnings("unused")
    private static void runTests() {
        // Tests:
        System.out.println("Running MSVC Hash Tests...");

        CharacterSet characterSet = new CharacterSet(PermutationStringGenerator.ALLOWED_CHARACTERS_ALPHABET);

        // im_select -> hash = 10358682
        // im_sele, size: 2 (Suffix Tables Disabled due to small size)
        // im_sel, size: 3 (Suffix Tables Disabled due to small size.)
        // im_se, size: 4 (Suffix Tables Enabled: 26ms, Disabled: 1.4s), 37 hashes
        // im_s, size: 5 (Suffix Tables Enabled: 315ms, Disabled: 20s), 217 hashes, Ryzen 9 7900X: 37ms
        // im_, size: 6 (Suffix Tables Enabled: 4s, Disabled: 351.88s), 1036 hashes, Ryzen 9 7900X: 103ms
        // im, size: 7 (This works, but it's too slow for me to want to make it into a test actually run.), 14788 hashes complete (Ryzen 9 7900X, Disabled: 339s, Enabled: 2s)
        // 1:496:272,2:497:273,3:498:278,4:499:279,5:500:276
        runTest("im_sele", 2, "1:496:272,2:497:273,3:498:278,4:499:279,5:500:276", characterSet, "ct");
        runTest("im_sel", 3, "1:496:272,2:497:273,3:498:278,4:499:279,5:500:276", characterSet, "ect");
        runTest("im_se", 4, "1:496:272,2:497:273,3:498:278,4:499:279,5:500:276", characterSet, "lect");
        runTest("im_se", 4, "1:496:272,2:497:273,3:498:278,4:499:279,5:500:276", characterSet, "lect");
        runTest("im_s", 5, "1:496:272,2:497:273,3:498:278,4:499:279,5:500:276", characterSet, "elect");
        runTest("im_s", 5, "1:496:272,2:497:273,3:498:278,4:499:279,5:500:276", characterSet, "elect");
        runTest("im_", 6, "1:496:272,2:497:273,3:498:278,4:499:279,5:500:276", characterSet, "select");
        runTest("im_", 6, "1:496:272,2:497:273,3:498:278,4:499:279,5:500:276", characterSet, "select");

        // im_cav_flash -> hash = 693301698
        // im_cav_, size: 5 (Suffix Tables Enabled: 250ms, Disabled: 24s), 194 hashes, Ryzen 9 7900X: 25ms
        // 1:282:437,2:283:438,3:284:439,4:285:440,5:286:441
        runTest("im_cav_", 5, "1:282:437,2:283:438,3:284:439,4:285:440,5:286:441", characterSet, "flash");
        runTest("im_cav_", 5, "1:282:437,2:283:438,3:284:439,4:285:440,5:286:441", characterSet, "flash");

        // im_swp_ripple -> hash = A841D101
        // im_swp_, size: 6 (Suffix Tables Enabled: 1.4s, Disabled: 54s), 523 hashes, 75ms
        // b_0:123:523,c_0:124:538,b_1:124:522,c_1:125:537,b_2:125:521,c_2:126:536
        runTest("im_swp_", 6, "b_0:123:523,c_0:124:538,b_1:124:522,c_1:125:537,b_2:125:521,c_2:126:536", characterSet, "ripple");
        runTest("im_swp_", 6, "b_0:123:523,c_0:124:538,b_1:124:522,c_1:125:537,b_2:125:521,c_2:126:536", characterSet, "ripple");

        // im_cav_ -> I'm not sure what the real solution is, but one viable solution is "sekpool". hash = -1442661551
        // im_cav_, size: 7, 31527 hashes
        // 1:11:896-898,2:12:895-897,3:13:900-903,4:14:899-902
        runTest("im_cav_", 7, "1:11:896-898,2:12:895-897,3:13:900-903,4:14:899-902", characterSet, "sekpool", "pt_pool");

        runTest("im_swp_", 6, "1:440:721", characterSet, "splash");
        runTest("im_swp_", 6, "1:440:721", characterSet, "splash");

        System.out.println("Tests Complete.");
        System.out.println();
    }

    private static void runTest(String prefix, int substringLength, String hashTargetsStr, CharacterSet characterSet, String... expectedResults) {
        List<String> results = runTest(prefix, substringLength, characterSet, hashTargetsStr);

        for (int i = 0; i < expectedResults.length; i++) {
            String expectedResult = expectedResults[i];
            if (!results.contains(expectedResult))
                throw new RuntimeException("TEST FAILED! Expected to find '" + expectedResult + "' as one of the substrings generated, but it wasn't found!");
        }

        StringBuilder builder = new StringBuilder(prefix);
        for (int i = 0; i < substringLength; i++)
            builder.append('?');

        System.out.println("TEST PASSED! Found substring(s) " + Arrays.toString(expectedResults) + " for " + builder + ".");
    }

    private static List<String> runTest(String prefix, int substringLength, CharacterSet characterSet, String hashTargetsStr) {
        int msvcPrefixHash = FroggerHashUtil.getMsvcC1FullHash(prefix);

        MsvcHashTarget[] hashTargets = parseHashTargets(hashTargetsStr);
        SCMsvcHashSearch.HashBounds hashBounds = new SCMsvcHashSearch.HashBounds(msvcPrefixHash, substringLength, characterSet);
        IntList msvcHashes = hashBounds.calculateFullMsvcHashes(hashTargets);

        List<String> results = new ArrayList<>();
        for (int i = 0; i < msvcHashes.size(); i++)
            results.addAll(findSolutions(prefix, hashBounds, hashTargets, msvcHashes.get(i), null));
        return results;
    }

    private static MsvcHashTarget[] parseHashTargets(String hashTargetsStr) {
        String[] split = hashTargetsStr.split(",");
        MsvcHashTarget[] hashTargets = new MsvcHashTarget[split.length];
        for (int i = 0; i < split.length; i++) {
            String[] split2 = split[i].split(":");
            hashTargets[i] = new MsvcHashTarget(split2[0], HashRange.parseRange(split2[1], HashRangeType.PSYQ), HashRange.parseRange(split2[2], HashRangeType.MSVC));
        }

        return hashTargets;
    }
}