package calcwin.script

/**
 * Built-in script content shipped with the calculator.
 *
 * The sample is deliberately small but exercises everything the Programming panel
 * supports: a delayed definition, `Print` capture (including inside a loop), a
 * multi-line bracketed `For[...]` statement, a suppressed assignment, and three CAS
 * results (Solve / Integrate / N). Every statement is verified against the live
 * Symja engine by `ScriptEngineTest`.
 */
object ScriptSamples {
    /** File name shown for the built-in sample. */
    const val SAMPLE_FILE_NAME: String = "sample.wl"

    /** File name shown for a brand-new (empty) script. */
    const val NEW_FILE_NAME: String = "untitled.wl"

    /** Default script loaded when the Programming panel opens. */
    val DEFAULT_SCRIPT: String = """
        (* CalcWin script sample: definitions, printing, loops and CAS *)
        f[x_] := x^2 + 1
        Print["f(3) = ", f[3]]

        s = 0;
        For[i = 1, i <= 5, i++,
          s = s + i;
          Print["i = ", i, "  running sum = ", s]
        ];
        Print["sum 1..5 = ", s]

        Solve[x^2 == 4, x]
        Integrate[x^2, x]
        N[Pi, 20]
    """.trimIndent()

}
