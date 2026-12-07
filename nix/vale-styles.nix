# The Vale style `just android labels-check` reads. Upstream rules come from
# the pinned inputs in flake.nix; the build strips each upstream `level` so
# `.config/vale-ui.ini` owns every level, and overlays the repo's own rules and
# vocabulary from `.config/vale/local/`. The dev shell links the output at
# `target/vale/styles`, the path the config names.
#
# Only the rules that can fire on a UI label are here. A label is a noun
# phrase, an imperative or a two-sentence note, so the heading rules, the
# document-shape rules and the density rules have nothing to read and would
# only add a name the level gate has to keep in step. `PassiveVoice` and
# `NegatedSubject` are here although the config drops them: the gate wants
# every rule of the style named, so the decision sits beside the rule name
# instead of in a comment about a rule nobody can see.
{
  runCommandLocal,
  yq-go,
  vale-ai-tells,
  vale-google,
  vale-microsoft,
  vale-write-good,
  local,
}:
let
  ai = "${vale-ai-tells}/styles/ai-tells";
  google = "${vale-google}/Google";
  microsoft = "${vale-microsoft}/Microsoft";
  writeGood = "${vale-write-good}/write-good";
in
runCommandLocal "blustroke-vale-styles" { nativeBuildInputs = [ yq-go ]; } ''
  mkdir -p "$out/Prose" "$out/config/vocabularies/Prose"

  for rule in \
    AICompoundPhrases \
    AnthropomorphicCognition \
    AnthropomorphicJustification \
    BareNames \
    ClosingPleasantries \
    ConclusionMarkers \
    ConsequenceClause \
    DoubleHyphen \
    ExplainerLeads \
    FalseExclusivity \
    FillerPhrases \
    FormalRegister \
    FormalTransitions \
    HedgingPhrases \
    JourneyMetaphors \
    LabelAndExplain \
    NegatedObject \
    NegatedSubject \
    OpeningCliches \
    OverusedVocabulary \
    PromotionalPuffery \
    PseudoCleft \
    RestatementMarkers \
    ServesAsDodge \
    ShellNounCopula \
    ShipOveruse \
    StructureAnnouncements \
    SycophancyMarkers \
    UnpackExplore \
    UrgencyInflation \
    VagueAttributions \
  ; do
    sed '/^level: /d' "${ai}/$rule.yml" > "$out/Prose/$rule.yml"
  done

  sed '/^level: /d' "${google}/Latin.yml" > "$out/Prose/Latin.yml"
  sed '/^level: /d' "${microsoft}/Passive.yml" > "$out/Prose/PassiveVoice.yml"
  sed '/^level: /d' "${microsoft}/Semicolon.yml" > "$out/Prose/Semicolon.yml"
  sed '/^level: /d' "${microsoft}/SentenceLength.yml" > "$out/Prose/SentenceLength.yml"
  sed '/^level: /d' "${microsoft}/Wordiness.yml" > "$out/Prose/Wordiness.yml"
  sed '/^level: /d' "${writeGood}/Weasel.yml" > "$out/Prose/Weasel.yml"

  # write-good's weasel list is written for essays. Three of its tokens name an
  # exact quantity in a label: "several hypotheses" is a count, "a tiny USB
  # dongle" is a size, and "a boost is a number" is a type. None of them hedge.
  yq -i '.tokens -= ["several", "tiny", "is a number"]' "$out/Prose/Weasel.yml"

  cp -r ${local}/. "$out/"
''
