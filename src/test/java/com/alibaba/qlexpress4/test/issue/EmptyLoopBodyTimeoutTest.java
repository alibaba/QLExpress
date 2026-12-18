package com.alibaba.qlexpress4.test.issue;

import java.util.Arrays;
import java.util.Collections;

import com.alibaba.qlexpress4.Express4Runner;
import com.alibaba.qlexpress4.InitOptions;
import com.alibaba.qlexpress4.QLOptions;
import com.alibaba.qlexpress4.QLResult;
import com.alibaba.qlexpress4.exception.QLErrorCodes;
import com.alibaba.qlexpress4.exception.QLTimeoutException;

import org.junit.Assert;
import org.junit.Test;

/**
 * QvmInstructionVisitor.loopBodyVisitorDefinition returned QLambdaDefinitionEmpty for a body written as {},
 * which carries no CheckTimeOutInstruction, so the loop never reached a timeout checkpoint. Only the
 * documented timeout guard bounded such a loop, and it was unreachable.
 */
public class EmptyLoopBodyTimeoutTest {
    
    private static final long TIMEOUT_MILLIS = 300L;
    
    private static final QLOptions TIMEOUT_OPTIONS = QLOptions.builder().timeoutMillis(TIMEOUT_MILLIS).build();
    
    private final Express4Runner runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
    
    @Test
    public void whileLoopWithEmptyBodyTimesOut() {
        assertTimeout("while (true) {}");
    }
    
    @Test
    public void forLoopWithoutAnyClauseTimesOut() {
        assertTimeout("for (;;) {}");
    }
    
    @Test
    public void forLoopWithConstantConditionAndEmptyBodyTimesOut() {
        assertTimeout("for (int i = 0; true; i++) {}");
    }
    
    @Test
    public void whileBodyWithOnlyNewLinesTimesOut() {
        assertTimeout("while (true) {\n" + "\n" + "}");
    }
    
    @Test
    public void nestedEmptyBodyLoopTimesOut() {
        assertTimeout("for (int i = 0; i < 3; i++) {\n" + "  while (true) {}\n" + "}");
    }
    
    @Test
    public void finiteLoopWithEmptyBodyStillCompletes() {
        QLResult forRes = runner.execute("for (int i = 0; i < 100; i++) {}", Collections.emptyMap(), TIMEOUT_OPTIONS);
        Assert.assertNull(forRes.getResult());
        
        QLResult forEachRes =
            runner.execute("s = 0;\n" + "for (x : new int[]{1, 2, 3}) {}\n" + "s;", Collections.emptyMap(),
                TIMEOUT_OPTIONS);
        Assert.assertEquals(0, forEachRes.getResult());
    }
    
    @Test
    public void emptyBodyLoopWithoutTimeoutOptionIsUnaffected() {
        QLResult result = runner.execute("a = 1;\n" + "while (false) {}\n" + "b = 2;\n" + "[a, b];",
            Collections.emptyMap(), QLOptions.DEFAULT_OPTIONS);
        Assert.assertEquals(Arrays.asList(1, 2), result.getResult());
    }
    
    @Test
    public void emptyBodyForEachOverNullableElementsIsUnaffected() {
        // the fix keeps the iteration variable unbound, so no conversion is attempted for an empty body
        QLResult result = runner.execute("for (int x : new Integer[]{null, 1}) {}", Collections.emptyMap(),
            TIMEOUT_OPTIONS);
        Assert.assertNull(result.getResult());
    }
    
    private void assertTimeout(String script) {
        try {
            runner.execute(script, Collections.emptyMap(), TIMEOUT_OPTIONS);
            Assert.fail("the empty loop body must be bounded by the timeout option: " + script);
        }
        catch (QLTimeoutException expected) {
            Assert.assertEquals(QLErrorCodes.SCRIPT_TIME_OUT.name(), expected.getErrorCode());
        }
    }
}
