package com.alibaba.qlexpress4.test.issue;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

import com.alibaba.qlexpress4.Express4Runner;
import com.alibaba.qlexpress4.InitOptions;
import com.alibaba.qlexpress4.QLOptions;
import com.alibaba.qlexpress4.QLResult;
import com.alibaba.qlexpress4.exception.QLRuntimeException;
import com.alibaba.qlexpress4.security.QLSecurityStrategy;

import org.junit.Assert;
import org.junit.Test;

/**
 * The finally block must run on every way out of a try statement, including the path where no
 * catch clause handles the error. Before the fix, TryCatchInstruction.execute() called finally
 * only after tryCatchResult() returned, so an escaping error skipped the cleanup code entirely.
 */
public class TryCatchFinallyOnEscapeTest {
    
    private static final InitOptions INIT_OPTIONS =
        InitOptions.builder().securityStrategy(QLSecurityStrategy.open()).build();
    
    private static final QLOptions EXPORT_OPTIONS = QLOptions.builder().polluteUserContext(true).build();
    
    private final Express4Runner runner = new Express4Runner(INIT_OPTIONS);
    
    @Test
    public void finallyRunsWhenRuntimeErrorEscapesTry() {
        Map<String, Object> context = new HashMap<>();
        String script = "n = 0;\n" + "try {\n" + "  1 / 0;\n" + "} finally {\n" + "  n = 1;\n" + "}\n" + "n;";
        try {
            runner.execute(script, context, EXPORT_OPTIONS);
            Assert.fail("the division error should still reach the caller");
        }
        catch (QLRuntimeException expected) {
            Assert.assertEquals("the escaping error must not be swallowed by the fix", 1,
                ((Number)context.get("n")).intValue());
        }
    }
    
    @Test
    public void finallyRunsWhenThrowStatementEscapesTry() {
        Map<String, Object> context = new HashMap<>();
        String script = "n = 0;\n" + "try {\n" + "  throw \"boom\";\n" + "} finally {\n" + "  n = 1;\n" + "}\n" + "n;";
        try {
            runner.execute(script, context, EXPORT_OPTIONS);
            Assert.fail("the thrown value should still reach the caller");
        }
        catch (QLRuntimeException expected) {
            Assert.assertEquals(1, ((Number)context.get("n")).intValue());
        }
    }
    
    @Test
    public void innerFinallyRunsBeforeOuterCatchHandlesTheError() {
        String script = "n = 0;\n" + "try {\n" + "  try {\n" + "    throw \"inner\";\n" + "  } finally {\n"
            + "    n = 1;\n" + "  }\n" + "} catch (Object caught) {\n" + "}\n" + "n;";
        QLResult result = runner.execute(script, new HashMap<>(), QLOptions.DEFAULT_OPTIONS);
        Assert.assertEquals(1, result.getResult());
    }
    
    @Test
    public void finallyRunsWhenCaughtErrorIsRethrown() {
        String script = "n = 0;\n" + "m = 0;\n" + "try {\n" + "  try {\n" + "    throw \"a\";\n"
            + "  } catch (Object origin) {\n" + "    throw \"b\";\n" + "  } finally {\n" + "    n = 1;\n"
            + "  }\n" + "} catch (Object replaced) {\n" + "  m = 2;\n" + "}\n" + "[n, m];";
        QLResult result = runner.execute(script, new HashMap<>(), QLOptions.DEFAULT_OPTIONS);
        Assert.assertEquals("finally must run even though the catch clause throws again",
            Arrays.asList(1, 2), result.getResult());
    }
    
    @Test
    public void finallyRunsWhenJavaLevelErrorEscapesTry() {
        String script = "cleaned = 0;\n" + "failed = 0;\n" + "try {\n" + "  try {\n"
            + "    int bad = \"not a number\";\n" + "  } finally {\n" + "    cleaned = 1;\n" + "  }\n"
            + "} catch (Object e) {\n" + "  failed = 2;\n" + "}\n" + "[cleaned, failed];";
        QLResult result = runner.execute(script, new HashMap<>(), QLOptions.DEFAULT_OPTIONS);
        Assert.assertEquals("the conversion error must reach the outer catch after finally",
            Arrays.asList(1, 2), result.getResult());
    }
    
    @Test
    public void finallyRunsForNormalCompletionAndReturn() {
        String normal = "n = 0;\n" + "try {\n" + "  n = 5;\n" + "} finally {\n" + "  n = 1;\n" + "}\n" + "n;";
        Assert.assertEquals(1, runner.execute(normal, new HashMap<>(), QLOptions.DEFAULT_OPTIONS).getResult());
        
        Map<String, Object> context = new HashMap<>();
        String withReturn = "g = 0;\n" + "function f() {\n" + "  try {\n" + "    return 7;\n" + "  } finally {\n"
            + "    g = 2;\n" + "  }\n" + "}\n" + "r = f();\n" + "[r, g];";
        QLResult result = runner.execute(withReturn, context, QLOptions.DEFAULT_OPTIONS);
        Assert.assertEquals(Arrays.asList(7, 2), result.getResult());
    }
    
    @Test
    public void finallyStillRunsOnBreakAndContinue() {
        String withBreak = "result = 0;\n" + "for (int i = 0; i < 10; i++) {\n" + "  try {\n"
            + "    if (i == 2) { break; }\n" + "    result = result + 1;\n" + "  } catch (Exception e) {\n"
            + "  } finally {\n" + "    result = result * 100;\n" + "  }\n" + "}\n" + "result;";
        Assert.assertEquals(1010000,
            runner.execute(withBreak, new HashMap<>(), QLOptions.DEFAULT_OPTIONS).getResult());
        
        String withContinue = "result = 0;\n" + "for (int i = 0; i < 5; i++) {\n" + "  try {\n"
            + "    if (i == 3) { continue; }\n" + "    result = result + i;\n" + "  } catch (Exception e) {\n"
            + "  } finally {\n" + "  }\n" + "}\n" + "result;";
        Assert.assertEquals(7, runner.execute(withContinue, new HashMap<>(), QLOptions.DEFAULT_OPTIONS)
            .getResult());
    }
    
    @Test
    public void finallyValueDoesNotReplaceTryExpressionResult() {
        String script = "x = try {\n" + "  1 / 0;\n" + "} catch (Object e) {\n" + "  9;\n" + "} finally {\n"
            + "  5;\n" + "};\n" + "x;";
        Assert.assertEquals(9, runner.execute(script, new HashMap<>(), QLOptions.DEFAULT_OPTIONS).getResult());
    }
}
