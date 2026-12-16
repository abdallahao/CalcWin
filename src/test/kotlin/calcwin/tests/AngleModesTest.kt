package calcwin.tests

import calcwin.input.Parser
import calcwin.math.AngleFunctionMap
import calcwin.math.AngleMode
import calcwin.math.AstLowering
import calcwin.math.CalcType
import calcwin.math.EvalConfig
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AngleModesTest {
    private fun cfg(mode: AngleMode, type: CalcType = CalcType.SYMBOLIC) =
        EvalConfig(angleMode = mode, calcType = type)

    @Test
    fun `sin 30 in degree radian and gradian`() {
        assertEquals("1/2", TestSupport.text("sin(30)", cfg(AngleMode.DEG)))
        assertEquals("1/2", TestSupport.text("sin(pi/6)", cfg(AngleMode.RAD)))
        assertEquals("1/2", TestSupport.text("sin(100/3)", cfg(AngleMode.GRAD)))
        assertEquals("0.5", TestSupport.text("sin(30)", cfg(AngleMode.DEG, CalcType.DECIMAL)))
        assertEquals("0.5", TestSupport.text("sin(pi/6)", cfg(AngleMode.RAD, CalcType.DECIMAL)))
        // 30 gradians = 27 degrees; Symja keeps the exact form in symbolic mode.
        assertTrue(
            TestSupport.text("sin(30)", cfg(AngleMode.GRAD)).startsWith("sin("),
            "expected symbolic sin(...) for 30 gradians",
        )
        assertTrue(
            TestSupport.text("sin(30)", cfg(AngleMode.GRAD, CalcType.DECIMAL)).startsWith("0.45399"),
        )
    }

    @Test
    fun `cos tan cot sec csc in degrees`() {
        assertEquals("1/2", TestSupport.text("cos(60)", cfg(AngleMode.DEG)))
        assertEquals("1", TestSupport.text("tan(45)", cfg(AngleMode.DEG)))
        assertEquals("1", TestSupport.text("cot(45)", cfg(AngleMode.DEG)))
        assertEquals("2", TestSupport.text("sec(60)", cfg(AngleMode.DEG)))
        assertEquals("2", TestSupport.text("csc(30)", cfg(AngleMode.DEG)))
    }

    @Test
    fun `inverse trig returns the selected angle unit`() {
        assertEquals("30", TestSupport.text("arcsin(0.5)", cfg(AngleMode.DEG)))
        assertEquals("pi/6", TestSupport.text("arcsin(0.5)", cfg(AngleMode.RAD)))
        assertEquals("100/3", TestSupport.text("arcsin(0.5)", cfg(AngleMode.GRAD)))

        assertEquals("60", TestSupport.text("arccos(0.5)", cfg(AngleMode.DEG)))
        assertEquals("pi/3", TestSupport.text("arccos(0.5)", cfg(AngleMode.RAD)))

        assertEquals("45", TestSupport.text("arctan(1)", cfg(AngleMode.DEG)))
        assertEquals("pi/4", TestSupport.text("arctan(1)", cfg(AngleMode.RAD)))

        assertEquals("45", TestSupport.text("atan2(1,1)", cfg(AngleMode.DEG)))
        assertEquals("pi/4", TestSupport.text("atan2(1,1)", cfg(AngleMode.RAD)))
        assertEquals("50", TestSupport.text("atan2(1,1)", cfg(AngleMode.GRAD)))
    }

    @Test
    fun `arg uses the selected angle unit`() {
        assertEquals("45", TestSupport.text("arg(1+i)", cfg(AngleMode.DEG)))
        assertEquals("pi/4", TestSupport.text("arg(1+i)", cfg(AngleMode.RAD)))
        assertEquals("50", TestSupport.text("arg(1+i)", cfg(AngleMode.GRAD)))
    }

    @Test
    fun `hyperbolic functions are not angle wrapped`() {
        assertEquals("0", TestSupport.text("sinh(0)", cfg(AngleMode.DEG)))
        val deg = AstLowering.lower(Parser.parse("sinh(1)"), cfg(AngleMode.DEG))
        assertEquals("Sinh[1]", deg)
    }

    @Test
    fun `lowering emits the expected Symja wrapper names`() {
        assertTrue(AstLowering.lower(Parser.parse("sin(30)"), cfg(AngleMode.DEG)).contains("SinDegree[30]"))
        assertTrue(AstLowering.lower(Parser.parse("sin(30)"), cfg(AngleMode.RAD)).contains("Sin[30]"))
        assertTrue(AstLowering.lower(Parser.parse("sin(30)"), cfg(AngleMode.GRAD)).contains("SinGradian[30]"))
        // Decimal literals are exact rationals in SYMBOLIC mode: 0.5 -> (1 / 2).
        assertTrue(AstLowering.lower(Parser.parse("arcsin(0.5)"), cfg(AngleMode.DEG)).contains("ArcSinDegree[(1 / 2)]"))
        assertTrue(AstLowering.lower(Parser.parse("arcsin(0.5)"), cfg(AngleMode.RAD)).contains("ArcSin[(1 / 2)]"))
        assertTrue(AstLowering.lower(Parser.parse("arcsin(0.5)"), cfg(AngleMode.RAD, CalcType.DECIMAL)).contains("ArcSin[0.5]"))
        assertTrue(AstLowering.lower(Parser.parse("atan2(1,1)"), cfg(AngleMode.DEG)).contains("ArcTanDegree[1, 1]"))
        assertTrue(AstLowering.lower(Parser.parse("atan2(1,1)"), cfg(AngleMode.RAD)).contains("ArcTan[1, 1]"))
        assertTrue(AstLowering.lower(Parser.parse("arg(1+i)"), cfg(AngleMode.DEG)).contains("ArgDegree[(1 + I)]"))
        assertFalse(AstLowering.lower(Parser.parse("sin(30)"), cfg(AngleMode.DEG)).contains("Sin["))
    }

    @Test
    fun `angle function map covers trig inverse arg and vector angle`() {
        assertEquals("SinDegree", AngleFunctionMap.symjaName("Sin", AngleMode.DEG))
        assertEquals("SinGradian", AngleFunctionMap.symjaName("Sin", AngleMode.GRAD))
        assertEquals("Sin", AngleFunctionMap.symjaName("Sin", AngleMode.RAD))
        assertEquals("ArcSinDegree", AngleFunctionMap.symjaName("ArcSin", AngleMode.DEG))
        assertEquals("ArcTanGradian", AngleFunctionMap.symjaName("ArcTan", AngleMode.GRAD))
        assertEquals("ArgDegree", AngleFunctionMap.symjaName("Arg", AngleMode.DEG))
        assertEquals("VectorAngleDegree", AngleFunctionMap.symjaName("VectorAngle", AngleMode.DEG))
        assertEquals("ArgDegree", AngleFunctionMap.argFunction(AngleMode.DEG))
        assertEquals("ArgGradian", AngleFunctionMap.argFunction(AngleMode.GRAD))
        assertEquals("Arg", AngleFunctionMap.argFunction(AngleMode.RAD))
        assertTrue(AngleFunctionMap.isInverse("ArcSin"))
        assertFalse(AngleFunctionMap.isInverse("Sin"))
        assertEquals("°", AngleFunctionMap.angleUnitSuffix(AngleMode.DEG))
        assertEquals("", AngleFunctionMap.angleUnitSuffix(AngleMode.RAD))
    }
}
