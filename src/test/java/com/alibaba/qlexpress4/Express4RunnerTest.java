package com.alibaba.qlexpress4;

import com.alibaba.fastjson2.JSONObject;
import com.alibaba.qlexpress4.annotation.QLFunction;
import com.alibaba.qlexpress4.aparser.ImportManager;
import com.alibaba.qlexpress4.aparser.InterpolationMode;
import com.alibaba.qlexpress4.api.BatchAddFunctionResult;
import com.alibaba.qlexpress4.exception.QLErrorCodes;
import com.alibaba.qlexpress4.exception.QLException;
import com.alibaba.qlexpress4.exception.QLRuntimeException;
import com.alibaba.qlexpress4.exception.QLSyntaxException;
import com.alibaba.qlexpress4.exception.QLTimeoutException;
import com.alibaba.qlexpress4.inport.MyDesk;
import com.alibaba.qlexpress4.runtime.*;
import com.alibaba.qlexpress4.runtime.context.DynamicVariableContext;
import com.alibaba.qlexpress4.runtime.context.ExpressContext;
import com.alibaba.qlexpress4.runtime.data.DataValue;
import com.alibaba.qlexpress4.runtime.function.ExtensionFunction;
import com.alibaba.qlexpress4.runtime.function.LazyArgCustomFunction;
import com.alibaba.qlexpress4.runtime.trace.ExpressionTrace;
import com.alibaba.qlexpress4.runtime.trace.TracePointTree;
import com.alibaba.qlexpress4.security.QLSecurityStrategy;
import com.alibaba.qlexpress4.test.function.HelloFunction;
import com.alibaba.qlexpress4.test.inport.alias.Aa;
import com.alibaba.qlexpress4.test.inport.alias.Bb;
import com.alibaba.qlexpress4.test.qlalias.Order;
import com.alibaba.qlexpress4.test.qlalias.Patient;
import com.alibaba.qlexpress4.test.qlalias.Person;
import com.alibaba.qlexpress4.test.qlalias.User;
import org.junit.Assert;
import org.junit.Test;

import java.lang.reflect.Member;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import static org.junit.Assert.*;

/**
 * Author: DQinYuan
 */
public class Express4RunnerTest {
    
    @Test
    public void parseToCacheTest() {
        // tag::parseToCache[]
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        express4Runner.parseToDefinitionWithCache("a+b");
        // end::parseToCache[]
    }
    
    @Test
    public void addFunctionsDefinedInScriptTest()
        throws InterruptedException {
        // tag::addFunctionsDefinedInScript[]
        Express4Runner express4Runner =
            new Express4Runner(InitOptions.builder().securityStrategy(QLSecurityStrategy.open()).build());
        BatchAddFunctionResult addResult = express4Runner.addFunctionsDefinedInScript(
            "function myAdd(a,b) {\n" + "    return a+b;" + "}\n" + "\n" + "function getCurrentTime() {\n"
                + "    return System.currentTimeMillis();\n" + "}" + "\n" + "defineTime=System.currentTimeMillis();\n"
                + "function defineTime() {\n" + "    return defineTime;" + "}\n",
            ExpressContext.EMPTY_CONTEXT,
            QLOptions.DEFAULT_OPTIONS);
        assertEquals(3, addResult.getSucc().size());
        QLResult result = express4Runner.execute("myAdd(1,2)", Collections.emptyMap(), QLOptions.DEFAULT_OPTIONS);
        assertEquals(3, result.getResult());
        
        QLResult resultCurTime1 =
            express4Runner.execute("getCurrentTime()", Collections.emptyMap(), QLOptions.DEFAULT_OPTIONS);
        Thread.sleep(1000);
        QLResult resultCurTime2 =
            express4Runner.execute("getCurrentTime()", Collections.emptyMap(), QLOptions.DEFAULT_OPTIONS);
        assertNotSame(resultCurTime1.getResult(), resultCurTime2.getResult());
        
        /*
         * The defineTime variable is defined outside the function and is initialized when the function is defined;
         * it is not recalculated afterward, so the value returned is always the time at which the function was defined.
         */
        QLResult resultDefineTime1 =
            express4Runner.execute("defineTime()", Collections.emptyMap(), QLOptions.DEFAULT_OPTIONS);
        Thread.sleep(1000);
        QLResult resultDefineTime2 =
            express4Runner.execute("defineTime()", Collections.emptyMap(), QLOptions.DEFAULT_OPTIONS);
        assertSame(resultDefineTime1.getResult(), resultDefineTime2.getResult());
        // end::addFunctionsDefinedInScript[]
    }
    
    @Test
    public void expressionTraceTest() {
        // tag::expressionTrace[]
        Express4Runner express4Runner = new Express4Runner(InitOptions.builder().traceExpression(true).build());
        express4Runner.addFunction("myTest", (Predicate<Integer>)i -> i > 10);
        
        Map<String, Object> context = new HashMap<>();
        context.put("a", true);
        QLResult result = express4Runner
            .execute("a && (!myTest(11) || false)", context, QLOptions.builder().traceExpression(true).build());
        Assert.assertFalse((Boolean)result.getResult());
        
        List<ExpressionTrace> expressionTraces = result.getExpressionTraces();
        Assert.assertEquals(1, expressionTraces.size());
        ExpressionTrace expressionTrace = expressionTraces.get(0);
        Assert.assertEquals("OPERATOR && false\n" + "  | VARIABLE a true\n" + "  | OPERATOR || false\n"
            + "      | OPERATOR ! false\n" + "          | FUNCTION myTest true\n" + "              | VALUE 11 11\n"
            + "      | VALUE false false\n", expressionTrace.toPrettyString(0));
        
        // short circuit
        context.put("a", false);
        QLResult resultShortCircuit = express4Runner.execute("(a && true) && (!myTest(11) || false)",
            context,
            QLOptions.builder().traceExpression(true).build());
        Assert.assertFalse((Boolean)resultShortCircuit.getResult());
        ExpressionTrace expressionTraceShortCircuit = resultShortCircuit.getExpressionTraces().get(0);
        Assert.assertEquals(
            "OPERATOR && false\n" + "  | OPERATOR && false\n" + "      | VARIABLE a false\n" + "      | VALUE true \n"
                + "  | OPERATOR || \n" + "      | OPERATOR ! \n" + "          | FUNCTION myTest \n"
                + "              | VALUE 11 \n" + "      | VALUE false \n",
            expressionTraceShortCircuit.toPrettyString(0));
        Assert.assertTrue(expressionTraceShortCircuit.getChildren().get(0).isEvaluated());
        Assert.assertFalse(expressionTraceShortCircuit.getChildren().get(1).isEvaluated());
        
        // in
        QLResult resultIn = express4Runner
            .execute("'ab' in ['cc', 'dd', 'ff']", context, QLOptions.builder().traceExpression(true).build());
        Assert.assertFalse((Boolean)resultIn.getResult());
        ExpressionTrace expressionTraceIn = resultIn.getExpressionTraces().get(0);
        Assert
            .assertEquals(
                "OPERATOR in false\n" + "  | VALUE 'ab' ab\n" + "  | LIST [ [cc, dd, ff]\n" + "      | VALUE 'cc' cc\n"
                    + "      | VALUE 'dd' dd\n" + "      | VALUE 'ff' ff\n",
                expressionTraceIn.toPrettyString(0));
        // end::expressionTrace[]
        
        QLResult resultTernary = express4Runner
            .execute("true? 2: 1;false? 2: 1", context, QLOptions.builder().traceExpression(true).build());
        Assert.assertEquals("OPERATOR ? 2\n" + "  | VALUE true true\n" + "  | VALUE 2 2\n" + "  | VALUE 1 \n",
            resultTernary.getExpressionTraces().get(0).toPrettyString(0));
        Assert.assertEquals("OPERATOR ? 1\n" + "  | VALUE false false\n" + "  | VALUE 2 \n" + "  | VALUE 1 1\n",
            resultTernary.getExpressionTraces().get(1).toPrettyString(0));
        
        QLResult resultIf = express4Runner
            .execute("if(true) {11} else {13}", context, QLOptions.builder().traceExpression(true).build());
        Assert.assertEquals("IF if 11\n" + "  | VALUE true true\n" + "  | BLOCK { 11\n" + "      | VALUE 11 11\n"
            + "  | BLOCK { \n" + "      | VALUE 13 \n", resultIf.getExpressionTraces().get(0).toPrettyString(0));
        
        QLResult resultAssign =
            express4Runner.execute("aab = 11", context, QLOptions.builder().traceExpression(true).build());
        Assert.assertEquals("OPERATOR = 11\n" + "  | VARIABLE aab null\n" + "  | VALUE 11 11\n",
            resultAssign.getExpressionTraces().get(0).toPrettyString(0));
        
        QLResult resultAssignChange = express4Runner.execute("aab = 111",
            Collections.singletonMap("aab", 100),
            QLOptions.builder().traceExpression(true).build());
        Assert.assertEquals("OPERATOR = 111\n" + "  | VARIABLE aab 100\n" + "  | VALUE 111 111\n",
            resultAssignChange.getExpressionTraces().get(0).toPrettyString(0));
        
        QLResult resultAssignFunctionCall = express4Runner.execute("m = {bbb:6};aaa = () -> m;aaa().bbb=10;m.bbb",
            new HashMap<>(),
            QLOptions.builder().traceExpression(true).build());
        Assert.assertEquals(10, resultAssignFunctionCall.getResult());
        Assert.assertEquals("OPERATOR = {bbb=10}\n" + "  | VARIABLE m null\n" + "  | MAP { {bbb=10}\n",
            resultAssignFunctionCall.getExpressionTraces().get(0).toPrettyString(0));
        Assert.assertEquals("OPERATOR = 10\n" + "  | FIELD bbb 6\n" + "      | FUNCTION aaa \n" + "  | VALUE 10 10\n",
            resultAssignFunctionCall.getExpressionTraces().get(2).toPrettyString(0));
        
        QLResult resultBlock = express4Runner
            .execute("a = {m=10;m+11}", new HashMap<>(), QLOptions.builder().traceExpression(true).build());
        Assert.assertEquals(
            "OPERATOR = 21\n" + "  | VARIABLE a null\n" + "  | BLOCK { 21\n" + "      | OPERATOR = 10\n"
                + "          | VARIABLE m null\n" + "          | VALUE 10 10\n" + "      | OPERATOR + 21\n"
                + "          | VARIABLE m 10\n" + "          | VALUE 11 11\n",
            resultBlock.getExpressionTraces().get(0).toPrettyString(0));
        
        QLResult resultNestedIf = express4Runner.execute("if(false) {11} else if (1>10) {15} else {}",
            new HashMap<>(),
            QLOptions.builder().traceExpression(true).build());
        Assert.assertEquals(
            "IF if null\n" + "  | VALUE false false\n" + "  | BLOCK { \n" + "      | VALUE 11 \n" + "  | IF if null\n"
                + "      | OPERATOR > false\n" + "          | VALUE 1 1\n" + "          | VALUE 10 10\n"
                + "      | BLOCK { \n" + "          | VALUE 15 \n" + "      | BLOCK { null\n",
            resultNestedIf.getExpressionTraces().get(0).toPrettyString(0));
        
        QLResult resultLocalVeriableStmt =
            express4Runner.execute("int a = 1;", new HashMap<>(), QLOptions.builder().traceExpression(true).build());
        Assert.assertEquals("STATEMENT int null\n",
            resultLocalVeriableStmt.getExpressionTraces().get(0).toPrettyString(0));
        
        QLResult resultThrow = express4Runner
            .execute("if (true) 10 else throw 1", new HashMap<>(), QLOptions.builder().traceExpression(true).build());
        Assert.assertEquals("IF if 10\n" + "  | VALUE true true\n" + "  | VALUE 10 10\n" + "  | STATEMENT throw \n",
            resultThrow.getExpressionTraces().get(0).toPrettyString(0));
        
        QLResult resultIfWithFunctionCall = express4Runner
            .execute("if (myTest(11)) 10 else 1", new HashMap<>(), QLOptions.builder().traceExpression(true).build());
        Assert.assertEquals("IF if 10\n" + "  | FUNCTION myTest true\n" + "      | VALUE 11 11\n" + "  | VALUE 10 10\n"
            + "  | VALUE 1 \n", resultIfWithFunctionCall.getExpressionTraces().get(0).toPrettyString(0));
        
        QLResult resultWhile = express4Runner
            .execute("while(false) {m=10}", new HashMap<>(), QLOptions.builder().traceExpression(true).build());
        Assert.assertEquals("STATEMENT while null\n", resultWhile.getExpressionTraces().get(0).toPrettyString(0));
        
        // traditional for statement test
        QLResult resultTraditionalFor = express4Runner
            .execute("for(int i=0; i<3; i++) {i}", new HashMap<>(), QLOptions.builder().traceExpression(true).build());
        Assert.assertEquals("STATEMENT for null\n",
            resultTraditionalFor.getExpressionTraces().get(0).toPrettyString(0));
        
        // for each statement test
        QLResult resultForEach = express4Runner.execute("for(int item : [1,2,3]) {item}",
            new HashMap<>(),
            QLOptions.builder().traceExpression(true).build());
        Assert.assertEquals("STATEMENT for null\n", resultForEach.getExpressionTraces().get(0).toPrettyString(0));
        
        // function statement test
        QLResult resultFunction = express4Runner.execute("function testFunc() {return 10}",
            new HashMap<>(),
            QLOptions.builder().traceExpression(true).build());
        Assert.assertEquals("DEFINE_FUNCTION testFunc null\n",
            resultFunction.getExpressionTraces().get(0).toPrettyString(0));
        
        // macro statement test
        QLResult resultMacro = express4Runner
            .execute("macro testMacro {return 20}", new HashMap<>(), QLOptions.builder().traceExpression(true).build());
        Assert.assertEquals("DEFINE_MACRO testMacro null\n",
            resultMacro.getExpressionTraces().get(0).toPrettyString(0));
        
        // break statement test
        QLResult resultBreak =
            express4Runner.execute("break", new HashMap<>(), QLOptions.builder().traceExpression(true).build());
        Assert.assertEquals("STATEMENT break null\n", resultBreak.getExpressionTraces().get(0).toPrettyString(0));
        
        // continue statement test
        QLResult resultContinue =
            express4Runner.execute("continue", new HashMap<>(), QLOptions.builder().traceExpression(true).build());
        Assert.assertEquals("STATEMENT continue null\n", resultContinue.getExpressionTraces().get(0).toPrettyString(0));
        
        QLResult resultReturn =
            express4Runner.execute("return 1+1", new HashMap<>(), QLOptions.builder().traceExpression(true).build());
        Assert.assertEquals("RETURN return 2\n" + "  | OPERATOR + 2\n" + "      | VALUE 1 1\n" + "      | VALUE 1 1\n",
            resultReturn.getExpressionTraces().get(0).toPrettyString(0));
        
        QLResult resultEmptyStmt =
            express4Runner.execute(";;;;", new HashMap<>(), QLOptions.builder().traceExpression(true).build());
        Assert.assertEquals(1, resultEmptyStmt.getExpressionTraces().size());
        Assert.assertEquals("STATEMENT ; \n", resultEmptyStmt.getExpressionTraces().get(0).toPrettyString(0));
        
        QLResult resultEmptyStmtFilter =
            express4Runner.execute("a=1;;;;", new HashMap<>(), QLOptions.builder().traceExpression(true).build());
        Assert.assertEquals(1, resultEmptyStmtFilter.getExpressionTraces().size());
        
        Map<String, Object> switchCtx = new HashMap<>();
        switchCtx.put("a", 1);
        switchCtx.put("b", 29);
        QLResult resultSwitch = express4Runner.execute(
            "switch (a + b) {\n" + "  case 30:\n" + "    result = a * 2;\n" + "    break;\n" + "  default:\n"
                + "    result = 0;\n" + "}\nreturn result;",
            switchCtx,
            QLOptions.builder().traceExpression(true).build());
        Assert.assertEquals(2, resultSwitch.getResult());
        Assert.assertEquals(
            "SWITCH switch null\n" + "  | OPERATOR + 30\n" + "      | VARIABLE a 1\n" + "      | VARIABLE b 29\n"
                + "  | VALUE 30 30\n" + "  | BLOCK result null\n" + "      | OPERATOR = 2\n"
                + "          | VARIABLE result null\n" + "          | OPERATOR * 2\n" + "              | VARIABLE a 1\n"
                + "              | VALUE 2 2\n" + "      | STATEMENT break null\n" + "  | BLOCK result \n"
                + "      | OPERATOR = \n" + "          | VARIABLE result \n" + "          | VALUE 0 \n",
            resultSwitch.getExpressionTraces().get(0).toPrettyString(0));
        QLResult resultSelect = express4Runner.execute("${a} + 1 == 2",
            Collections.singletonMap("a", 1),
            QLOptions.builder().traceExpression(true).build());
        Assert.assertEquals(
            "OPERATOR == true\n" + "  | OPERATOR + 2\n" + "      | PRIMARY ${a} 1\n" + "      | VALUE 1 1\n"
                + "  | VALUE 2 2\n",
            resultSelect.getExpressionTraces().get(0).toPrettyString(0));
    }
    
    @Test
    public void getExpressionTracePointsTest() {
        // tag::getExpressionTracePoints[]
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        TracePointTree tracePointTree = express4Runner.getExpressionTracePoints("1+3+5*ab+9").get(0);
        Assert.assertEquals("OPERATOR +\n" + "  | OPERATOR +\n" + "      | OPERATOR +\n" + "          | VALUE 1\n"
            + "          | VALUE 3\n" + "      | OPERATOR *\n" + "          | VALUE 5\n" + "          | VARIABLE ab\n"
            + "  | VALUE 9\n", tracePointTree.toPrettyString(0));
        // end::getExpressionTracePoints[]
        
        TracePointTree tracePointTreeFunction =
            express4Runner.getExpressionTracePoints("ab && (myTest(1,2) || false)").get(0);
        Assert.assertEquals(
            "OPERATOR &&\n" + "  | VARIABLE ab\n" + "  | OPERATOR ||\n" + "      | FUNCTION myTest\n"
                + "          | VALUE 1\n" + "          | VALUE 2\n" + "      | VALUE false\n",
            tracePointTreeFunction.toPrettyString(0));
        
        TracePointTree tracePointIn = express4Runner.getExpressionTracePoints("'ab' in ['cc', 'dd', 'ff']").get(0);
        Assert.assertEquals("OPERATOR in\n" + "  | VALUE 'ab'\n" + "  | LIST [\n" + "      | VALUE 'cc'\n"
            + "      | VALUE 'dd'\n" + "      | VALUE 'ff'\n", tracePointIn.toPrettyString(0));
    }
    
    @Test
    public void checkSyntaxTest() {
        // tag::checkSyntax[]
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        try {
            express4Runner.check("a+b;\n(a+b");
            fail();
        }
        catch (QLSyntaxException e) {
            assertEquals(2, e.getLineNo());
            assertEquals(5, e.getColNo());
            assertEquals("SYNTAX_ERROR", e.getErrorCode());
            // <EOF> represents the end of script
            assertEquals(
                "[Error SYNTAX_ERROR: mismatched input '<EOF>' expecting ')']\n" + "[Near: a+b; (a+b<EOF>]\n"
                    + "                ^^^^^\n" + "[Line: 2, Column: 5]",
                e.getMessage());
        }
        // end::checkSyntax[]
        
        try {
            express4Runner.check("sellerId in [1001] || (sellerId not in [1001])");
            fail();
        }
        catch (QLSyntaxException e) {
            assertEquals(
                "[Error SYNTAX_ERROR: mismatched input 'not' expecting ')']\n"
                    + "[Near: ...[1001] || (sellerId not in [1001])]\n" + "                              ^^^\n"
                    + "[Line: 1, Column: 33]",
                e.getMessage());
        }
    }
    
    @Test
    public void addAliasTest() {
        // tag::addAlias[]
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        // add custom function zero
        express4Runner.addFunction("zero", (String ignore) -> 0);
        
        // keyword alias
        assertTrue(express4Runner.addAlias("如果", "if"));
        assertTrue(express4Runner.addAlias("则", "then"));
        assertTrue(express4Runner.addAlias("否则", "else"));
        assertTrue(express4Runner.addAlias("返回", "return"));
        // operator alias
        assertTrue(express4Runner.addAlias("大于", ">"));
        // function alias
        assertTrue(express4Runner.addAlias("零", "zero"));
        
        Map<String, Object> context = new HashMap<>();
        context.put("语文", 90);
        context.put("数学", 90);
        context.put("英语", 90);
        
        Object result = express4Runner
            .execute("如果 (语文 + 数学 + 英语 大于 270) 则 {返回 1;} 否则 {返回 零();}", context, QLOptions.DEFAULT_OPTIONS)
            .getResult();
        assertEquals(0, result);
        // end::addAlias[]
    }
    
    @Test
    public void inTest() {
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        express4Runner.addAlias("属于", "in");
        assertTrue(
            (Boolean)express4Runner.execute("1 属于 [1,2]", new HashMap<>(), QLOptions.DEFAULT_OPTIONS).getResult());
        assertFalse(
            (Boolean)express4Runner.execute("1 属于 [3,2]", new HashMap<>(), QLOptions.DEFAULT_OPTIONS).getResult());
    }
    
    @Test
    public void cacheDocTest() {
        // tag::cacheSwitch[]
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        // open cache switch
        express4Runner.execute("1+2", new HashMap<>(), QLOptions.builder().cache(true).build());
        // end::cacheSwitch[]
    }
    
    @Test
    public void docQuickStartTest() {
        // tag::firstQl[]
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        Map<String, Object> context = new HashMap<>();
        context.put("a", 1);
        context.put("b", 2);
        context.put("c", 3);
        Object result = express4Runner.execute("a + b * c", context, QLOptions.DEFAULT_OPTIONS).getResult();
        assertEquals(7, result);
        // end::firstQl[]
    }
    
    @Test
    public void docAddFunctionAndOperatorTest() {
        // tag::addFunctionAndOperator[]
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        // custom function
        express4Runner.addVarArgsFunction("join",
            params -> Arrays.stream(params).map(Object::toString).collect(Collectors.joining(",")));
        Object resultFunction =
            express4Runner.execute("join(1,2,3)", Collections.emptyMap(), QLOptions.DEFAULT_OPTIONS).getResult();
        assertEquals("1,2,3", resultFunction);
        
        // custom operator
        express4Runner.addOperatorBiFunction("join", (left, right) -> left + "," + right);
        Object resultOperator =
            express4Runner.execute("1 join 2 join 3", Collections.emptyMap(), QLOptions.DEFAULT_OPTIONS).getResult();
        assertEquals("1,2,3", resultOperator);
        // end::addFunctionAndOperator[]
    }
    
    @Test
    public void docImportJavaTest() {
        // tag::importJavaCls[]
        Express4Runner express4Runner = new Express4Runner(InitOptions.builder()
            // open security strategy, which allows access to all Java classes within the application.
            .securityStrategy(QLSecurityStrategy.open())
            .build());
        // Import Java classes using the import statement.
        Map<String, Object> params = new HashMap<>();
        params.put("a", 1);
        params.put("b", 2);
        Object result =
            express4Runner
                .execute("import com.alibaba.qlexpress4.QLImportTester;" + "QLImportTester.add(a,b)",
                    params,
                    QLOptions.DEFAULT_OPTIONS)
                .getResult();
        Assert.assertEquals(3, result);
        // end::importJavaCls[]
    }
    
    @Test
    public void docDefaultImportJavaTest() {
        // tag::defaultImport[]
        Express4Runner express4Runner = new Express4Runner(InitOptions.builder()
            .addDefaultImport(
                Collections.singletonList(ImportManager.importCls("com.alibaba.qlexpress4.QLImportTester")))
            .securityStrategy(QLSecurityStrategy.open())
            .build());
        Object result =
            express4Runner.execute("QLImportTester.add(1,2)", Collections.emptyMap(), QLOptions.DEFAULT_OPTIONS)
                .getResult();
        Assert.assertEquals(3, result);
        // end::defaultImport[]
    }
    
    @Test
    public void newlineMigrationTest() {
        // tag::newlineMigrationTest[]
        Express4Runner strict = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        Express4Runner legacy = new Express4Runner(InitOptions.builder().strictNewLines(false).build());
        String script = "total = 10\n- 3\n+ 5;";
        String readTotal = script + " return total;";
        assertEquals(5, strict.execute(script, new HashMap<>(), QLOptions.DEFAULT_OPTIONS).getResult());
        assertEquals(10, strict.execute(readTotal, new HashMap<>(), QLOptions.DEFAULT_OPTIONS).getResult());
        assertEquals(12, legacy.execute(readTotal, new HashMap<>(), QLOptions.DEFAULT_OPTIONS).getResult());
        // end::newlineMigrationTest[]

        String continued = "total = 10 -\n3 +\n5; return total;";
        assertEquals(12, strict.execute(continued, new HashMap<>(), QLOptions.DEFAULT_OPTIONS).getResult());
    }

    @Test
    public void legacyNewlineSyntaxTest() {
        Express4Runner strict = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        Express4Runner legacy = new Express4Runner(InitOptions.builder().strictNewLines(false).build());
        String[] scripts = {"return (true\n&& false);", "return (false\n|| true);", "return ('a'\n+ 'b');",
            "return 2 > 0\n? 1 : 2;", "if (true) { x = 1; }if (true) { x = 2; }",
            "{ x = 1; } { x = 2; }", "if (true) { x = 1; }x = 2;"};
        for (String script : scripts) {
            assertThrows(QLSyntaxException.class, () -> strict.check(script));
            legacy.check(script);
        }
    }

    @Test
    public void notStrictNewLinesTest() {
        Express4Runner express4Runner = new Express4Runner(InitOptions.builder().strictNewLines(false).build());
        String script = "商家应收=\n    价格\n   - 饭卡商家承担\n   + 平台补贴";
        Map<String, Object> context = new HashMap<>();
        context.put("价格", 10);
        context.put("饭卡商家承担", 3);
        context.put("平台补贴", 5);
        QLResult result = express4Runner.execute(script, context, QLOptions.DEFAULT_OPTIONS);
        Assert.assertEquals(12, ((Number)result.getResult()).intValue());
        
        QLResult result1 =
            express4Runner.execute("if (价格>5) {\n return 10;\n}\nreturn 100;", context, QLOptions.DEFAULT_OPTIONS);
        Assert.assertEquals(10, ((Number)result1.getResult()).intValue());
    }
    
    @Test
    public void chineseParenAsVarName() {
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        Map<String, Object> context = new HashMap<>();
        context.put("客户（年龄）", 21);
        context.put("客户（等级）", 3);
        QLResult result = express4Runner.execute("客户（年龄）+ 客户（等级）", context, QLOptions.DEFAULT_OPTIONS);
        Assert.assertEquals(24, ((Number)result.getResult()).intValue());
    }
    
    @Test
    public void invokeDefaultMethodTest() {
        Express4Runner express4Runner = new Express4Runner(InitOptions.builder()
            .addDefaultImport(Collections.singletonList(ImportManager.importPack("com.alibaba.qlexpress4.inport")))
            .securityStrategy(QLSecurityStrategy.open())
            .build());
        Object result = express4Runner
            .execute("a = new InterWithDefaultImplChild();a.haha()", Collections.emptyMap(), QLOptions.DEFAULT_OPTIONS)
            .getResult();
        Assert.assertEquals("haha", result);
        
        Object result1 =
            express4Runner
                .execute("a = new InterWithDefaultImplGrandPaChild();a.haha()",
                    Collections.emptyMap(),
                    QLOptions.DEFAULT_OPTIONS)
                .getResult();
        Assert.assertEquals("grandPa", result1);
        
        Map<String, String> map = new HashMap<>();
        map.put("a", "123");
        map.put("b", "456");
        map.put("c", "789");
        
        Map<String, Object> context = new HashMap<>();
        context.put("map", map);
        map.entrySet().parallelStream().map(en -> en.getKey() + ":" + en.getValue()).collect(Collectors.toList());
        Object result2 = express4Runner.execute(
            "map.entrySet()"
                + ".parallelStream().map(en -> en.getKey() + \":\" + en.getValue()).collect(Collectors.toList())",
            context,
            QLOptions.DEFAULT_OPTIONS).getResult();
        Assert.assertEquals(Arrays.asList("a:123", "b:456", "c:789"), result2);
    }
    
    @Test
    public void concurrentCacheTest()
        throws InterruptedException {
        int threadCount = 5;
        ExecutorService pool = Executors.newFixedThreadPool(threadCount);
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        String expression = "a+b*c";
        
        for (int i = 0; i < threadCount; i++) {
            pool.submit(() -> {
                Map<String, Object> context = new HashMap<>();
                context.put("a", 1);
                context.put("b", 2);
                context.put("c", 3);
                
                express4Runner.execute(expression, context, QLOptions.builder().cache(true).build()).getResult();
            });
        }
        
        pool.shutdown();
        long start = System.currentTimeMillis();
        pool.awaitTermination(10, TimeUnit.SECONDS);
        
        long cost = System.currentTimeMillis() - start;
        Assert.assertTrue(cost < 5000);
    }
    
    @Test
    public void compileCacheEvictsFailedEntriesTest() {
        Express4Runner runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        QLOptions cacheOpts = QLOptions.builder().cache(true).build();
        
        // Step 1: A syntactically invalid script should fail
        String badScript = "1 +/";
        try {
            runner.execute(badScript, Collections.emptyMap(), cacheOpts);
            fail("Expected syntax error");
        }
        catch (QLSyntaxException e) {
            // expected
        }
        
        // Step 2: The same invalid script should still fail with the same error
        // (without the fix, it would fail because the poisoned future is cached;
        //  with the fix, it fails because the script is genuinely invalid — re-parsed each time)
        try {
            runner.execute(badScript, Collections.emptyMap(), cacheOpts);
            fail("Expected syntax error on retry");
        }
        catch (QLSyntaxException e) {
            // expected — same error, not a cached failure
        }
        
        // Step 3: A valid script that references the same token pattern should compile fine.
        // Without the fix, if a valid script happened to share a cache key with a previously
        // failed compilation, it would be blocked by the poisoned future.
        Map<String, Object> ctx = new HashMap<>();
        ctx.put("a", 10);
        ctx.put("b", 20);
        Object result = runner.execute("a + b", ctx, cacheOpts).getResult();
        assertEquals(30, result);
    }
    
    @Test
    public void compileCacheDoesNotLeakFailedEntriesTest() {
        Express4Runner runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        QLOptions cacheOpts = QLOptions.builder().cache(true).build();
        
        // Run multiple distinct failing scripts — none should poison the cache
        // or prevent subsequent valid scripts from being compiled
        for (int i = 0; i < 5; i++) {
            String badScript = "invalid_syntax_" + i + " @@@@";
            try {
                runner.execute(badScript, Collections.emptyMap(), cacheOpts);
                fail("Expected syntax error for: " + badScript);
            }
            catch (QLSyntaxException e) {
                // expected
            }
        }
        
        // Valid scripts should still compile and execute correctly with cache enabled
        Map<String, Object> ctx = new HashMap<>();
        ctx.put("x", 7);
        ctx.put("y", 3);
        Object result = runner.execute("x * y + 1", ctx, cacheOpts).getResult();
        assertEquals(22, result);
        
        // Same valid script should use the cache on second call
        Object result2 = runner.execute("x * y + 1", ctx, cacheOpts).getResult();
        assertEquals(22, result2);
    }
    
    @Test
    public void dollarVariableTest() {
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        Object result =
            express4Runner.execute("$a = 10; $a", Collections.emptyMap(), QLOptions.DEFAULT_OPTIONS).getResult();
        Assert.assertEquals(10, result);
    }
    
    @Test
    public void docTryCatchTest() {
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        Object result = express4Runner
            .execute("1 + try {\n" + "  100 + 1/0\n" + "} catch(e) {\n" + "  // Throw a zero-division exception\n"
                + "  11\n" + "}", Collections.emptyMap(), QLOptions.DEFAULT_OPTIONS)
            .getResult();
        Assert.assertEquals(12, result);
    }
    
    @Test
    public void docPreciseTest() {
        // tag::bigDecimalForPrecise[]
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        Object result = express4Runner.execute("0.1", Collections.emptyMap(), QLOptions.DEFAULT_OPTIONS).getResult();
        assertTrue(result instanceof BigDecimal);
        // end::bigDecimalForPrecise[]
        
        // tag::preciseComparisonWithJava[]
        assertNotEquals(0.3, 0.1 + 0.2, 0.0);
        assertTrue((Boolean)express4Runner.execute("0.3==0.1+0.2", Collections.emptyMap(), QLOptions.DEFAULT_OPTIONS)
            .getResult());
        // end::preciseComparisonWithJava[]
        
        // tag::preciseSwitch[]
        Map<String, Object> context = new HashMap<>();
        context.put("a", 0.1);
        context.put("b", 0.2);
        assertFalse((Boolean)express4Runner.execute("0.3==a+b", context, QLOptions.DEFAULT_OPTIONS).getResult());
        // open precise switch
        assertTrue((Boolean)express4Runner.execute("0.3==a+b", context, QLOptions.builder().precise(true).build())
            .getResult());
        // end::preciseSwitch[]
    }
    
    @Test
    public void securityStrategyTest()
        throws NoSuchMethodException, SecurityException, NoSuchFieldException {
        // tag::securityStrategyContextSetup[]
        MyDesk desk = new MyDesk();
        desk.setBook1("Thinking in Java");
        desk.setBook2("Effective Java");
        Map<String, Object> context = Collections.singletonMap("desk", desk);
        // end::securityStrategyContextSetup[]
        
        // tag::securityStrategyIsolation[]
        // default isolation strategy, no field or method can be found
        Express4Runner express4RunnerIsolation = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        assertErrorCode(express4RunnerIsolation, context, "desk.book1", "FIELD_NOT_FOUND");
        assertErrorCode(express4RunnerIsolation, context, "desk.getBook2()", "METHOD_NOT_FOUND");
        // end::securityStrategyIsolation[]
        
        // tag::securityStrategyBlackList[]
        // black list security strategy
        Set<Member> memberList = new HashSet<>();
        memberList.add(MyDesk.class.getMethod("getBook2"));
        Express4Runner express4RunnerBlackList = new Express4Runner(
            InitOptions.builder().securityStrategy(QLSecurityStrategy.blackList(memberList)).build());
        assertErrorCode(express4RunnerBlackList, context, "desk.book2", "FIELD_NOT_FOUND");
        Object resultBlack =
            express4RunnerBlackList.execute("desk.book1", context, QLOptions.DEFAULT_OPTIONS).getResult();
        Assert.assertEquals("Thinking in Java", resultBlack);
        // end::securityStrategyBlackList[]
        
        // tag::securityStrategyWhiteList[]
        // white list security strategy
        Express4Runner express4RunnerWhiteList = new Express4Runner(
            InitOptions.builder().securityStrategy(QLSecurityStrategy.whiteList(memberList)).build());
        Object resultWhite =
            express4RunnerWhiteList.execute("desk.getBook2()", context, QLOptions.DEFAULT_OPTIONS).getResult();
        Assert.assertEquals("Effective Java", resultWhite);
        assertErrorCode(express4RunnerWhiteList, context, "desk.getBook1()", "METHOD_NOT_FOUND");
        // end::securityStrategyWhiteList[]
        
        // tag::securityStrategyOpen[]
        // open security strategy
        Express4Runner express4RunnerOpen =
            new Express4Runner(InitOptions.builder().securityStrategy(QLSecurityStrategy.open()).build());
        Assert.assertEquals("Thinking in Java",
            express4RunnerOpen.execute("desk.book1", context, QLOptions.DEFAULT_OPTIONS).getResult());
        Assert.assertEquals("Effective Java",
            express4RunnerOpen.execute("desk.getBook2()", context, QLOptions.DEFAULT_OPTIONS).getResult());
        // end::securityStrategyOpen[]
    }
    
    @Test
    public void mapSetGetTest() {
        String script = "a = new HashMap<>();" + "a['aaa'] = 'bbb';" + "a";
        Express4Runner express4Runner =
            new Express4Runner(InitOptions.builder().securityStrategy(QLSecurityStrategy.open()).build());
        Object result = express4Runner.execute(script, Collections.emptyMap(), QLOptions.DEFAULT_OPTIONS).getResult();
        assertTrue(result instanceof HashMap);
        assertEquals("bbb", ((HashMap<?, ?>)result).get("aaa"));
    }
    
    @Test
    public void shortCircuitTest() {
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        assertTrue(
            (Boolean)express4Runner.execute("true && true && true", Collections.emptyMap(), QLOptions.DEFAULT_OPTIONS)
                .getResult());
        assertFalse(
            (Boolean)express4Runner.execute("true && false && (1/0)", Collections.emptyMap(), QLOptions.DEFAULT_OPTIONS)
                .getResult());
        assertTrue(
            (Boolean)express4Runner
                .execute("a = 1+1+1+1+1+1+1+1+1;" + "true && true && true",
                    Collections.emptyMap(),
                    QLOptions.DEFAULT_OPTIONS)
                .getResult());
        
        assertFalse((Boolean)express4Runner
            .execute("false || false || false", Collections.emptyMap(), QLOptions.DEFAULT_OPTIONS)
            .getResult());
        assertTrue(
            (Boolean)express4Runner.execute("false || true || (1/0)", Collections.emptyMap(), QLOptions.DEFAULT_OPTIONS)
                .getResult());
        assertTrue((Boolean)express4Runner
            .execute("(false && (1/0)) || true || (1/0)", Collections.emptyMap(), QLOptions.DEFAULT_OPTIONS)
            .getResult());
        
        assertErrorCode(express4Runner, "true && (1/0)", "INVALID_ARITHMETIC");
        
        // disable short circuit test
        QLOptions disableShortCircuitOp = QLOptions.builder().shortCircuitDisable(true).build();
        assertTrue(
            (Boolean)express4Runner.execute("false || false || true", Collections.emptyMap(), disableShortCircuitOp)
                .getResult());
        assertFalse(
            (Boolean)express4Runner.execute("(true && false) || false", Collections.emptyMap(), disableShortCircuitOp)
                .getResult());
    }
    
    @Test
    public void disableShortCircuitTest() {
        // tag::disableShortCircuit[]
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        // execute when enable short circuit (default)
        // `1/0` is short-circuited by the preceding `false`, so it won't throw an error.
        assertFalse((Boolean)express4Runner.execute("false && (1/0)", Collections.emptyMap(), QLOptions.DEFAULT_OPTIONS)
            .getResult());
        try {
            // execute when disable short circuit
            express4Runner.execute("false && (1/0)",
                Collections.emptyMap(),
                QLOptions.builder().shortCircuitDisable(true).build());
            fail();
        }
        catch (QLException e) {
            Assert.assertEquals("INVALID_ARITHMETIC", e.getErrorCode());
            Assert.assertEquals("Division by zero", e.getReason());
        }
        // end::disableShortCircuit[]
    }
    
    @Test
    public void assignTest() {
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        assertErrorCode(express4Runner, "1 = 0", "SYNTAX_ERROR");
    }
    
    @Test
    public void ifTest() {
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        QLOptions debugOptions = QLOptions.builder().build();
        Object result =
            express4Runner.execute("if (2==3) {if (2==2) 10} else 4", Collections.emptyMap(), debugOptions).getResult();
        assertEquals(4, result);
    }
    
    @Test
    public void debugExample() {
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        QLOptions debugOptions = QLOptions.builder().build();
        Object result = express4Runner.execute("1+1", Collections.emptyMap(), debugOptions).getResult();
        assertEquals(2, result);
        
        Object result1 =
            express4Runner.execute("false || true || (1/0)", Collections.emptyMap(), debugOptions).getResult();
        assertTrue((Boolean)result1);
    }
    
    @Test
    public void populateTest() {
        // tag::polluteUserContext[]
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        QLOptions populateOption = QLOptions.builder().polluteUserContext(true).build();
        Map<String, Object> populatedMap = new HashMap<>();
        populatedMap.put("b", 10);
        express4Runner.execute("a = 11;b = a", populatedMap, populateOption);
        assertEquals(11, populatedMap.get("a"));
        assertEquals(11, populatedMap.get("b"));
        
        // no population
        Map<String, Object> noPopulatedMap1 = new HashMap<>();
        express4Runner.execute("a = 11", noPopulatedMap1, QLOptions.DEFAULT_OPTIONS);
        assertFalse(noPopulatedMap1.containsKey("a"));
        
        Map<String, Object> noPopulatedMap2 = new HashMap<>();
        noPopulatedMap2.put("a", 10);
        assertEquals(19, express4Runner.execute("a = 19;a", noPopulatedMap2, QLOptions.DEFAULT_OPTIONS).getResult());
        assertEquals(10, noPopulatedMap2.get("a"));
        // end::polluteUserContext[]
    }
    
    @SuppressWarnings("unchecked")
    @Test
    public void mapLiteralTest() {
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        Map<String, Object> result = (Map<String, Object>)express4Runner
            .execute("{a:123,'b':'test'}", new HashMap<>(), QLOptions.DEFAULT_OPTIONS)
            .getResult();
        assertEquals(123, result.get("a"));
        assertEquals("test", result.get("b"));
    }
    
    @Test
    public void classFieldTest() {
        Express4Runner express4Runner =
            new Express4Runner(InitOptions.builder().securityStrategy(QLSecurityStrategy.open()).build());
        assertEquals(List.class,
            express4Runner.execute("List.class", Collections.emptyMap(), QLOptions.DEFAULT_OPTIONS).getResult());
        assertEquals(List.class,
            express4Runner.execute("java.util.List.class", Collections.emptyMap(), QLOptions.DEFAULT_OPTIONS)
                .getResult());
    }
    
    @Test
    public void invalidOperatorTest() {
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        assertErrorCode(express4Runner, "a abcd bb", "SYNTAX_ERROR");
        assertErrorCode(express4Runner, "import a.b v = 1", "SYNTAX_ERROR");
        assertErrorCode(express4Runner, "a.*bbb", "SYNTAX_ERROR");
    }
    
    @Test
    public void importNotAtBeginningTest() {
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        try {
            express4Runner
                .execute("a = 10;\n" + "import a.b.c;", new HashMap<>(), QLOptions.builder().cache(false).build());
            fail();
        }
        catch (QLSyntaxException e) {
            assertEquals("SYNTAX_ERROR", e.getErrorCode());
            assertEquals("Import statement is not at the beginning of the file.", e.getReason());
        }
    }
    
    @Test
    public void extensionFunctionTest() {
        // tag::extensionFunction[]
        // tag::defineExtensionFunctionByExtensionFunction[]
        ExtensionFunction helloFunction = new ExtensionFunction() {
            @Override
            public Class<?>[] getParameterTypes() {
                return new Class[0];
            }
            
            @Override
            public String getName() {
                return "hello";
            }
            
            @Override
            public Class<?> getDeclaringClass() {
                return String.class;
            }
            
            @Override
            public Object invoke(Object obj, Object[] args) {
                String originStr = (String)obj;
                return "Hello," + originStr;
            }
        };
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        express4Runner.addExtendFunction(helloFunction);
        Object result =
            express4Runner.execute("'jack'.hello()", Collections.emptyMap(), QLOptions.DEFAULT_OPTIONS).getResult();
        assertEquals("Hello,jack", result);
        // end::defineExtensionFunctionByExtensionFunction[]
        
        // tag::defineExtensionFunctionByQLFunctionalVarargs[]
        // simpler way to define extension function
        express4Runner.addExtendFunction("add",
            Number.class,
            params -> ((Number)params[0]).intValue() + ((Number)params[1]).intValue());
        QLResult resultAdd = express4Runner.execute("1.add(2)", Collections.emptyMap(), QLOptions.DEFAULT_OPTIONS);
        assertEquals(3, resultAdd.getResult());
        // end::defineExtensionFunctionByQLFunctionalVarargs[]
        
        // end::extensionFunction[]
        
        express4Runner.addExtendFunction("add2",
            Number.class,
            params -> ((Number)params[0]).intValue() + ((Number)params[1]).intValue() + ((Number)params[2]).intValue());
        QLResult resultAdd2 = express4Runner.execute("1.add2(2,3)", Collections.emptyMap(), QLOptions.DEFAULT_OPTIONS);
        assertEquals(6, resultAdd2.getResult());
    }
    
    @Test
    public void scripTimeoutTest() {
        // tag::scripTimeout[]
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        try {
            express4Runner.execute("while (true) {\n" + "  1+1\n" + "}",
                Collections.emptyMap(),
                QLOptions.builder().timeoutMillis(10L).build());
            fail("should timeout");
        }
        catch (QLTimeoutException e) {
            assertEquals(QLErrorCodes.SCRIPT_TIME_OUT.name(), e.getErrorCode());
        }
        // end::scripTimeout[]
        
        try {
            express4Runner.execute("while (2) {\n" + "  1+1\n" + "}",
                Collections.emptyMap(),
                QLOptions.builder().timeoutMillis(10L).build());
            fail("should exception");
        }
        catch (QLTimeoutException e) {
            fail();
        }
        catch (QLRuntimeException e) {
            assertEquals(QLErrorCodes.WHILE_CONDITION_BOOL_REQUIRED.name(), e.getErrorCode());
        }
    }
    
    @Test
    public void interpolationTest() {
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        Map<String, Object> context = new HashMap<>();
        context.put("a", 1);
        QLResult result = express4Runner.execute("\"Hello,${a+1}\"", context, QLOptions.DEFAULT_OPTIONS);
        Assert.assertEquals("Hello,2", result.getResult());
        
        // tag::disableInterpolation[]
        Express4Runner express4RunnerDisable = new Express4Runner(
            // disable string interpolation
            InitOptions.builder().interpolationMode(InterpolationMode.DISABLE).build());
        Assert.assertEquals("Hello,${ a + 1 }",
            express4RunnerDisable.execute("\"Hello,${ a + 1 }\"", context, QLOptions.DEFAULT_OPTIONS).getResult());
        Assert.assertEquals("Hello,${lll",
            express4RunnerDisable.execute("\"Hello,${lll\"", context, QLOptions.DEFAULT_OPTIONS).getResult());
        Assert.assertEquals("Hello,aaa $ lll\"\n\b",
            express4RunnerDisable.execute("\"Hello,aaa $ lll\\\"\n\b\"", context, QLOptions.DEFAULT_OPTIONS)
                .getResult());
        // end::disableInterpolation[]
    }
    
    @Test
    public void templateEngineTest() {
        // tag::templateEngine[]
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        Map<String, Object> context = new HashMap<>();
        context.put("a", 1);
        context.put("b", 2);
        context.put("c", "test");
        QLResult simpleTemplate = express4Runner.executeTemplate("a ${a};b ${b+2}", context, QLOptions.DEFAULT_OPTIONS);
        Assert.assertEquals("a 1;b 4", simpleTemplate.getResult());
        QLResult conditionTemplate =
            express4Runner.executeTemplate("m xx ${\n" + "  if (c like 't%') {\n" + "      'YYY'\n" + "  }\n" + "}",
                context,
                QLOptions.DEFAULT_OPTIONS);
        Assert.assertEquals("m xx YYY", conditionTemplate.getResult());
        QLResult multiLineTemplate = express4Runner.executeTemplate("m\n ${a}\n c", context, QLOptions.DEFAULT_OPTIONS);
        Assert.assertEquals("m\n 1\n c", multiLineTemplate.getResult());
        QLResult escapeStringTemplate =
            express4Runner.executeTemplate("m \n\"haha\" d\"", context, QLOptions.DEFAULT_OPTIONS);
        Assert.assertEquals("m \n\"haha\" d\"", escapeStringTemplate.getResult());
        // end::templateEngine[]
    }
    
    @Test
    public void logicAndTest() {
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        Object result =
            express4Runner.execute("null && true", Collections.emptyMap(), QLOptions.DEFAULT_OPTIONS).getResult();
        assertFalse((Boolean)result);
    }
    
    @Test
    public void numberTest() {
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        Object[][] scriptAndExpects =
            new Object[][] {{"12323", 12323}, {"2147483647", 2147483647}, {"9223372036854775807", 9223372036854775807L},
                {"18446744073709552000", new BigInteger("18446744073709552000")}, {"1.1", new BigDecimal("1.1")},
                {"1.25", 1.25d}, {"1.", 1.0}, {".1", new BigDecimal("0.1")}, {"0xfff", 4095}, {"0b11", 3}, {"072", 58},
                {"12e1", 120.0}, {"12.1E2", 1210.0}, {"10l", 10L}, {"10L", 10L}, {"10d", 10.0}, {"10.313D", 10.313d},
                {"10.2f", 10.2f}, {"10.2F", 10.2f}};
        
        for (Object[] scriptAndExpect : scriptAndExpects) {
            assertResultEquals(express4Runner, (String)scriptAndExpect[0], scriptAndExpect[1]);
        }
    }
    
    @Test
    public void numberAmbiguousValueTest() {
        Express4Runner express4Runner =
            new Express4Runner(InitOptions.builder().securityStrategy(QLSecurityStrategy.open()).build());
        Object result =
            express4Runner.execute("1.doubleValue()", new HashMap<>(), QLOptions.DEFAULT_OPTIONS).getResult();
        assertEquals(1d, result);
    }
    
    @Test
    public void errorReportColNumTest() {
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        try {
            express4Runner.execute("1+1;\n2+2;\n1+cc()", Collections.emptyMap(), QLOptions.DEFAULT_OPTIONS);
        }
        catch (QLRuntimeException e) {
            assertEquals(3, e.getColNo());
            assertEquals(3, e.getLineNo());
        }
        
        try {
            express4Runner.execute("1/0", Collections.emptyMap(), QLOptions.DEFAULT_OPTIONS);
        }
        catch (QLRuntimeException e) {
            assertEquals(2, e.getColNo());
            assertEquals(1, e.getLineNo());
        }
        
        try {
            express4Runner.execute("a[]", Collections.emptyMap(), QLOptions.DEFAULT_OPTIONS);
        }
        catch (QLSyntaxException e) {
            assertEquals(1, e.getLineNo());
            assertEquals(3, e.getColNo());
        }
    }
    
    // tag::annoObj[]
    public static class MyFunctionUtil {
        @QLFunction({"myAdd", "iAdd"})
        public int add(int a, int b) {
            return a + b;
        }
        
        @QLFunction("arr3")
        public static int[] array3(int a, int b, int c) {
            return new int[] {a, b, c};
        }
        
        @QLFunction("concat")
        public String concat(String a, String b) {
            return a + b;
        }
        
        @QLFunction({"addAll"})
        public List<Object> addAll(List<Object> list, Object... obs) {
            list.addAll(Arrays.asList(obs));
            return list;
        }
    }
    // end::annoObj[]
    
    @Test
    public void addFunctionByAnnotationTest() {
        // tag::addFunctionByAnnotationObject[]
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        BatchAddFunctionResult addResult = express4Runner.addObjFunction(new MyFunctionUtil());
        assertEquals(5, addResult.getSucc().size());
        Object result =
            express4Runner.execute("myAdd(1,2) + iAdd(5,6)", new HashMap<>(), QLOptions.DEFAULT_OPTIONS).getResult();
        assertEquals(14, result);
        express4Runner.addStaticFunction(MyFunctionUtil.class);
        Object result1 =
            express4Runner.execute("arr3(5,9,10)[2]", new HashMap<>(), QLOptions.DEFAULT_OPTIONS).getResult();
        assertEquals(10, result1);
        
        Object result2 =
            express4Runner.execute("concat('aa', null)", new HashMap<>(), QLOptions.DEFAULT_OPTIONS).getResult();
        assertEquals("aanull", result2);
        
        Object result3 = express4Runner
            .execute("l = [1,2];\naddAll(l, 'aa', 'bb', 'cc')", new HashMap<>(), QLOptions.DEFAULT_OPTIONS)
            .getResult();
        assertEquals(Arrays.asList(1, 2, "aa", "bb", "cc"), result3);
        // end::addFunctionByAnnotationObject[]
    }
    
    public static class OverloadService {
        public String format(String value) {
            return "S:" + value;
        }
        
        public String format(Integer left, int right) {
            return "I:" + left + "," + right;
        }
    }
    
    @Test
    public void addFunctionOfServiceMethodBasicTest() {
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        MyFunctionUtil service = new MyFunctionUtil();
        
        boolean added =
            express4Runner.addFunctionOfServiceMethod("svcAdd", service, "add", new Class<?>[] {int.class, int.class});
        assertTrue(added);
        
        Object result = express4Runner.execute("svcAdd(1,2)", new HashMap<>(), QLOptions.DEFAULT_OPTIONS).getResult();
        assertEquals(3, result);
    }
    
    @Test
    public void addFunctionOfServiceMethodOverloadTest() {
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        OverloadService service = new OverloadService();
        
        boolean addedFormatString =
            express4Runner.addFunctionOfServiceMethod("fmtStr", service, "format", new Class<?>[] {String.class});
        assertTrue(addedFormatString);
        Object resultStr =
            express4Runner.execute("fmtStr('x')", new HashMap<>(), QLOptions.DEFAULT_OPTIONS).getResult();
        assertEquals("S:x", resultStr);
        
        boolean addedFormatInt = express4Runner
            .addFunctionOfServiceMethod("fmtInt", service, "format", new Class<?>[] {Integer.class, int.class});
        assertTrue(addedFormatInt);
        Object resultInt =
            express4Runner.execute("fmtInt(null,2)", new HashMap<>(), QLOptions.DEFAULT_OPTIONS).getResult();
        assertEquals("I:null,2", resultInt);
    }
    
    @Test
    public void variableStartsWithWellNumber() {
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        HashMap<Object, Object> context = new HashMap<>();
        context.put("#cost", 10);
        Object result = express4Runner.execute("#cost + 1", context, QLOptions.DEFAULT_OPTIONS).getResult();
        assertEquals(11, result);
    }
    
    @Test
    public void customExpressKeyValue() {
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        
        Map<String, Object> attachments = new HashMap<>();
        
        Map<String, Object> subAttachA = new HashMap<>();
        subAttachA.put("aa", 123);
        
        Map<String, Object> subAttachB = new HashMap<>();
        subAttachB.put("bb", 12);
        
        attachments.put("a", subAttachA);
        attachments.put("b", subAttachB);
        
        QLOptions qlOptions = QLOptions.builder().attachments(attachments).build();
        Object result = express4Runner.execute("${/a/aa} + ${/b/bb}", new ExpressContext() {
            @Override
            public Value get(Map<String, Object> attachments, String variableName) {
                String[] split = variableName.split("/");
                Map<String, Object> subMap = (Map<String, Object>)attachments.get(split[1]);
                return new DataValue(subMap.get(split[2]));
            }
        }, qlOptions).getResult();
        assertEquals(135, result);
    }
    
    @Test
    public void getOutVarNamesTest() {
        // tag::getOutVarNames[]
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        Set<String> outVarNames =
            express4Runner.getOutVarNames("int a = 1, b = 10;\n" + "c = 11\n" + "e = a + b + c + d\n" + "f+e");
        Set<String> expectSet = new HashSet<>();
        expectSet.add("d");
        expectSet.add("f");
        assertEquals(expectSet, outVarNames);
        // end::getOutVarNames[]
        
        Set<String> outVarNames2 = express4Runner.getOutVarNames("if (true) {a = 10} else {a}");
        Set<String> expectSet2 = new HashSet<>();
        expectSet2.add("a");
        assertEquals(expectSet2, outVarNames2);
        
        Set<String> outVarNames3 = express4Runner.getOutVarNames("while (a>2) {a++;b=100} a+b");
        Set<String> expectSet3 = new HashSet<>();
        expectSet3.add("a");
        assertEquals(expectSet3, outVarNames3);
        
        express4Runner.addFunction("dd", () -> {
        });
        Set<String> outVarNames4 = express4Runner.getOutVarNames("cc(a,bc(2,m,1))\ndd(c)");
        Set<String> expectSet4 = new HashSet<>();
        expectSet4.add("a");
        expectSet4.add("m");
        expectSet4.add("c");
        Assert.assertEquals(expectSet4, outVarNames4);
        
        Set<String> outVarNames5 = express4Runner.getOutVarNames("resultSet = ''; " + "if (a == 11)" + "true");
        Set<String> expectSet5 = new HashSet<>();
        expectSet5.add("a");
        Assert.assertEquals(expectSet5, outVarNames5);
        Assert.assertEquals(Collections.singleton("a"), express4Runner.getOutVarNames("a=a+1"));
        Assert.assertEquals(Collections.singleton("a"), express4Runner.getOutVarNames("a+=1"));
        Assert.assertEquals(Collections.emptySet(), express4Runner.getOutVarNames("a=1;a=a+1"));
        Assert.assertEquals(Collections.emptySet(), express4Runner.getOutVarNames("a=1;a+=1"));
        Assert.assertEquals(Collections.singleton("a"), express4Runner.getOutVarNames("int a=a+1;"));
        Assert.assertEquals(Collections.emptySet(), express4Runner.getOutVarNames("int a=1;a=a+1"));
        
        Set<String> outVarNamesWithSelector = express4Runner.getOutVarNames("${0} + ${1}");
        Set<String> expectSetWithSelector = new HashSet<>();
        expectSetWithSelector.add("0");
        expectSetWithSelector.add("1");
        Assert.assertEquals(expectSetWithSelector, outVarNamesWithSelector);
        
        Set<String> outVarNamesWithDyString = express4Runner.getOutVarNames("\"Hello ${a+b}\"");
        Set<String> expectSetWithDyString = new HashSet<>();
        expectSetWithDyString.add("a");
        expectSetWithDyString.add("b");
        Assert.assertEquals(expectSetWithDyString, outVarNamesWithDyString);
        
        Set<String> outVarNamesWithClsName = express4Runner.getOutVarNames("Math.abs(1)");
        Assert.assertEquals(Collections.emptySet(), outVarNamesWithClsName);
        
        Set<String> outVarNamesWithQualified = express4Runner.getOutVarNames("java.lang.Math.abs(1)");
        Assert.assertEquals(Collections.emptySet(), outVarNamesWithQualified);
        
        Set<String> outVarNamesWithClsMethodCall = express4Runner.getOutVarNames("Arrays.asList(a,b)");
        Set<String> expectOutVarNamesWithClsMethodCall = new HashSet<>();
        expectOutVarNamesWithClsMethodCall.add("a");
        expectOutVarNamesWithClsMethodCall.add("b");
        Assert.assertEquals(expectOutVarNamesWithClsMethodCall, outVarNamesWithClsMethodCall);
        
        Set<String> outVarNamesEmptyCall = express4Runner.getOutVarNames("hello()");
        Assert.assertEquals(Collections.emptySet(), outVarNamesEmptyCall);
        
        // Test function parameters should not be included in outVarNames
        Set<String> outVarNamesExcludeParams =
            express4Runner.getOutVarNames("function sub(a, b) {\n" + "    return a-b;\n" + "}\n" + "return sub(x, y);");
        Set<String> expectOutVarNamesExcludeParams = new HashSet<>();
        expectOutVarNamesExcludeParams.add("x");
        expectOutVarNamesExcludeParams.add("y");
        Assert.assertEquals(expectOutVarNamesExcludeParams, outVarNamesExcludeParams);
        
        // switch
        Set<String> outVarNamesSwitch =
            express4Runner.getOutVarNames("int globalVar = 1;\n" + "int x = 2;\n" + "switch (x) {\n" + "  case 1:\n"
                + "    int localVar = 10;\n" + "    globalVar = localVar + externalVar;\n" + "    break;\n"
                + "  case 2:\n" + "    int y = externalVar2 + 10;\n" + "    break;\n" + "}\n" + "return globalVar;");
        Set<String> expectOutVarNamesSwitch = new HashSet<>();
        expectOutVarNamesSwitch.add("externalVar");
        expectOutVarNamesSwitch.add("externalVar2");
        Assert.assertEquals(expectOutVarNamesSwitch, outVarNamesSwitch);
        
        Set<String> outVarNamesSwitchNested =
            express4Runner.getOutVarNames("int x = 1;\n" + "int y = 2;\n" + "switch (x) {\n" + "  case 1:\n"
                + "    switch (y) {\n" + "      case 1:\n" + "        int temp = outerVar + 10;\n" + // 使用外部变量（在表达式中使用）
                "        break;\n" + "      case 2:\n" + "        int innerLocal = 20;\n"
                + "        innerLocal = innerVar;\n" + // 使用另一个外部变量（右侧）
                "        break;\n" + "    }\n" + "    break;\n" + "}\n");
        Set<String> expectOutVarNamesSwitchNested = new HashSet<>();
        expectOutVarNamesSwitchNested.add("outerVar");
        expectOutVarNamesSwitchNested.add("innerVar");
        Assert.assertEquals(expectOutVarNamesSwitchNested, outVarNamesSwitchNested);
        
        // switch expression
        Set<String> outVarNamesSwitchExpr =
            express4Runner.getOutVarNames("int x = 2;\n" + "result = switch (x) {\n" + "  case 1 -> externalVar1 + 10\n"
                + "  case 2 -> externalVar2 * 2\n" + "  default -> externalVar3\n" + "}");
        Set<String> expectOutVarNamesSwitchExpr = new HashSet<>();
        expectOutVarNamesSwitchExpr.add("externalVar1");
        expectOutVarNamesSwitchExpr.add("externalVar2");
        expectOutVarNamesSwitchExpr.add("externalVar3");
        Assert.assertEquals(expectOutVarNamesSwitchExpr, outVarNamesSwitchExpr);
    }
    
    @Test
    public void getOutVarNamesForEachLocalVariableTest() {
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        Set<String> actual = express4Runner
            .getOutVarNames("a = [1,2,2]\n" + "for(i : a) {\n" + "  if(i > 2) { return 1; }\n" + "}\n" + "return 0;");
        Assert.assertEquals(Collections.emptySet(), actual);
    }
    
    @Test
    public void getOutVarNamesForEachExternalVariablesTest() {
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        Set<String> actual = express4Runner
            .getOutVarNames("for(i : items) {\n" + "  if(i > threshold) { return i; }\n" + "}\n" + "return 0;");
        Set<String> expected = new HashSet<>();
        expected.add("items");
        expected.add("threshold");
        Assert.assertEquals(expected, actual);
    }
    
    @Test
    public void getOutVarNamesForEachTargetUsesOuterScopeTest() {
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        Set<String> actual =
            express4Runner.getOutVarNames("for(i : i) {\n" + "  if(i > 0) { return i; }\n" + "}\n" + "return 0;");
        Assert.assertEquals(Collections.singleton("i"), actual);
    }
    
    @Test
    public void getAssignVarNamesTest() {
        // tag::getAssignVarNames[]
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        
        // Simple assignment: 'a' is assigned
        Set<String> assignVars1 = express4Runner.getAssignVarNames("a = b");
        Assert.assertEquals(Collections.singleton("a"), assignVars1);
        
        // Typed declaration: 'a' is a local variable, not a context assignment
        Set<String> assignVars2 = express4Runner.getAssignVarNames("int a = 1;");
        Assert.assertEquals(Collections.emptySet(), assignVars2);
        
        // Multiple assignments with compound operator
        Set<String> assignVars3 = express4Runner.getAssignVarNames("a = 1; b += 1");
        Set<String> expectedSet3 = new HashSet<>();
        expectedSet3.add("a");
        expectedSet3.add("b");
        Assert.assertEquals(expectedSet3, assignVars3);
        
        // Both a and b are assigned (a first, then b using a)
        Set<String> assignVars4 = express4Runner.getAssignVarNames("a = 1; b = a + 1");
        Set<String> expectedSet4 = new HashSet<>();
        expectedSet4.add("a");
        expectedSet4.add("b");
        Assert.assertEquals(expectedSet4, assignVars4);
        // end::getAssignVarNames[]
        
        // Compound assignment only
        Assert.assertEquals(Collections.singleton("a"), express4Runner.getAssignVarNames("a += 1"));
        
        // Self-assignment after initial assignment
        Set<String> assignVarsSelf = express4Runner.getAssignVarNames("a = 1; a = a + 1");
        Assert.assertEquals(Collections.singleton("a"), assignVarsSelf);
        
        // Typed declarations are local, plain assignments are context-level
        Set<String> assignVarsDecl = express4Runner.getAssignVarNames("int a = 1, b = 10;\nc = 11\ne = a + b + c + d");
        Set<String> expectedSetDecl = new HashSet<>();
        expectedSetDecl.add("c");
        expectedSetDecl.add("e");
        Assert.assertEquals(expectedSetDecl, assignVarsDecl);
        
        // Verify complementarity: outVars and assignVars for the same script
        String script = "int a = 1, b = 10;\nc = 11\ne = a + b + c + d\nf + e";
        Set<String> outVars = express4Runner.getOutVarNames(script);
        Set<String> assignVars = express4Runner.getAssignVarNames(script);
        Set<String> expectedOut = new HashSet<>();
        expectedOut.add("d");
        expectedOut.add("f");
        Set<String> expectedAssign = new HashSet<>();
        expectedAssign.add("c");
        expectedAssign.add("e");
        Assert.assertEquals(expectedOut, outVars);
        Assert.assertEquals(expectedAssign, assignVars);
        
        // For-each loop variable is local; 'a' and 'sum' are context-level assignments
        Set<String> assignVarsForEach = express4Runner.getAssignVarNames("a = [1,2,3]\nfor(i : a) {\n  sum += i;\n}");
        Set<String> expectedForEach = new HashSet<>();
        expectedForEach.add("a");
        expectedForEach.add("sum");
        Assert.assertEquals(expectedForEach, assignVarsForEach);
        
        // If-else scoping: assignment inside block should still be collected
        Set<String> assignVarsIf = express4Runner.getAssignVarNames("if (true) {a = 10} else {a = 20}");
        Assert.assertEquals(Collections.singleton("a"), assignVarsIf);
        
        // While loop with increment and assignment
        Set<String> assignVarsWhile = express4Runner.getAssignVarNames("while (a > 2) {a++; b = 100}");
        Set<String> expectedWhile = new HashSet<>();
        expectedWhile.add("a");
        expectedWhile.add("b");
        Assert.assertEquals(expectedWhile, assignVarsWhile);
        
        // Field assignment should NOT include the base variable
        Set<String> assignVarsField = express4Runner.getAssignVarNames("obj.field = 10");
        Assert.assertEquals(Collections.emptySet(), assignVarsField);
        
        // Function parameters should not be in assign vars
        Set<String> assignVarsFunc =
            express4Runner.getAssignVarNames("function sub(a, b) {\n    return a - b;\n}\nresult = sub(x, y);");
        Assert.assertEquals(Collections.singleton("result"), assignVarsFunc);
        
        // Switch with typed declarations (local) - only untyped assignments collected
        Set<String> assignVarsSwitch = express4Runner.getAssignVarNames(
            "int x = 1;\nswitch (x) {\n  case 1:\n    int localVar = 10;\n    break;\n  case 2:\n    int y = 20;\n    break;\n}");
        Assert.assertEquals(Collections.emptySet(), assignVarsSwitch);
        
        // Selector variable assignment - not supported in current syntax
        // Set<String> assignVarsSelector = express4Runner.getAssignVarNames("${0} = ${1}");
        // Assert.assertEquals(Collections.singleton("0"), assignVarsSelector);
        
        // Expression with no assignments
        Assert.assertEquals(Collections.emptySet(), express4Runner.getAssignVarNames("a + b"));
        Assert.assertEquals(Collections.emptySet(), express4Runner.getAssignVarNames("hello()"));
        
        // Dynamic string assignment
        Set<String> assignVarsDyStr = express4Runner.getAssignVarNames("msg = \"Hello ${name}\"");
        Assert.assertEquals(Collections.singleton("msg"), assignVarsDyStr);
        
        // Increment in larger expression: b = a++ + 1 modifies both 'a' and 'b'
        Set<String> assignVarsIncExpr = express4Runner.getAssignVarNames("b = a++ + 1");
        Set<String> expectedIncExpr = new HashSet<>();
        expectedIncExpr.add("a");
        expectedIncExpr.add("b");
        Assert.assertEquals(expectedIncExpr, assignVarsIncExpr);
        
        // Decrement in assignment
        Set<String> assignVarsDecExpr = express4Runner.getAssignVarNames("b = --a");
        Set<String> expectedDecExpr = new HashSet<>();
        expectedDecExpr.add("a");
        expectedDecExpr.add("b");
        Assert.assertEquals(expectedDecExpr, assignVarsDecExpr);
    }
    
    @Test
    public void getOutVarNamesLambdaFormalParamsTest() {
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        // Lambda parameters (a, b) should not leak into outer scope
        // Only 'x' and 'y' should be reported as external variables
        Set<String> actual = express4Runner.getOutVarNames("f = (a, b) -> a + b;\n" + "return f(x, y);");
        Set<String> expected = new HashSet<>();
        expected.add("x");
        expected.add("y");
        Assert.assertEquals(expected, actual);
    }
    
    @Test
    public void getOutVarNamesLambdaSingleParamTest() {
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        // Single-parameter lambda: 'x' is a lambda param, not external
        // Only 'y' should be reported as external
        Set<String> actual = express4Runner.getOutVarNames("f = x -> x + 1;\n" + "return f(y);");
        Assert.assertEquals(Collections.singleton("y"), actual);
    }
    
    @Test
    public void getOutVarNamesLambdaParamNotLeakTest() {
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        // Lambda param 'a' should not leak: after the lambda,
        // 'a' used in 'a + 1' should be flagged as external
        Set<String> actual = express4Runner.getOutVarNames("f = (a) -> a + 1;\n" + "return a + 1;");
        Assert.assertEquals(Collections.singleton("a"), actual);
    }
    
    @Test
    public void getOutVarNamesCatchVariableTest() {
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        // Catch variable 'e' should not be reported as external
        // Only 'x' (used in try block) should be external
        Set<String> actual =
            express4Runner.getOutVarNames("try {\n" + "  println(x);\n" + "} catch(e) {\n" + "  println(e);\n" + "}");
        Assert.assertEquals(Collections.singleton("x"), actual);
    }
    
    @Test
    public void getOutVarNamesCatchVariableMultipleCatchesTest() {
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        // Multiple catch blocks: each catch variable should be scoped
        Set<String> actual =
            express4Runner.getOutVarNames("try {\n" + "  println(x);\n" + "} catch(RuntimeException e1) {\n"
                + "  println(e1);\n" + "} catch(Exception e2) {\n" + "  println(e2);\n" + "}");
        Assert.assertEquals(Collections.singleton("x"), actual);
    }
    
    @Test
    public void getOutVarNamesTraditionalForLoopTest() {
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        // Traditional for-loop variable 'i' should not leak into outer scope
        // 'n' is external, 'i' is local to the loop
        Set<String> actual = express4Runner.getOutVarNames(
            "int sum = 0;\n" + "for(int i = 0; i < n; i++) {\n" + "  sum += i;\n" + "}\n" + "return sum;");
        Assert.assertEquals(Collections.singleton("n"), actual);
    }
    
    @Test
    public void getOutVarNamesTraditionalForLoopVarNotLeakTest() {
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        // After the for-loop, 'i' should be flagged as external if used
        Set<String> actual =
            express4Runner.getOutVarNames("for(int i = 0; i < 10; i++) {\n" + "  println(i);\n" + "}\n" + "return i;");
        Assert.assertEquals(Collections.singleton("i"), actual);
    }
    
    @Test
    public void getOutVarAttrsTest() {
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        Assert.assertEquals(Arrays.asList("a.b.c", "a.b.d", "c.m"),
            flatOutVarAttrs(express4Runner.getOutVarAttrs("a.b.c+a.b.c-a.b.d*c.m")));
        Assert.assertEquals(Collections.singletonList("c.m"),
            flatOutVarAttrs(express4Runner.getOutVarAttrs("a=2;test(a.b.c,c.m)")));
        Assert.assertEquals(Arrays.asList("a.b", "c.m"),
            flatOutVarAttrs(express4Runner.getOutVarAttrs("a.b=2;test(c.m)")));
        Assert.assertEquals(Collections.singletonList("c"),
            flatOutVarAttrs(express4Runner.getOutVarAttrs("java.lang.Math.abs(c)")));
        Assert.assertEquals(Collections.emptyList(), flatOutVarAttrs(express4Runner.getOutVarAttrs("hello()")));
        Assert.assertEquals(Collections.singletonList("a"), flatOutVarAttrs(express4Runner.getOutVarAttrs("a=a+1")));
        Assert.assertEquals(Collections.singletonList("a"), flatOutVarAttrs(express4Runner.getOutVarAttrs("a+=1")));
        Assert.assertEquals(Collections.emptyList(), flatOutVarAttrs(express4Runner.getOutVarAttrs("a=1;a=a+1")));
        Assert.assertEquals(Collections.emptyList(), flatOutVarAttrs(express4Runner.getOutVarAttrs("a=1;a+=1")));
        Assert.assertEquals(Collections.singletonList("a"),
            flatOutVarAttrs(express4Runner.getOutVarAttrs("int a=a+1;")));
        Assert.assertEquals(Collections.emptyList(), flatOutVarAttrs(express4Runner.getOutVarAttrs("int a=1;a=a+1")));
        
        // Test function parameters should not be included in outVarAttrs
        Assert.assertEquals(Arrays.asList("x.prop", "y.value"),
            flatOutVarAttrs(express4Runner.getOutVarAttrs(
                "function sub(a, b) {\n" + "    return a.field - b.name;\n" + "}\n" + "return sub(x.prop, y.value);")));
        
        // switch
        Assert
            .assertEquals(Arrays.asList("e0.externalVar", "e1.externalVar2"),
                flatOutVarAttrs(express4Runner.getOutVarAttrs("int globalVar = 1;\n" + "int x = 2;\n" + "switch (x) {\n"
                    + "  case 1:\n" + "    int localVar = 10;\n" + "    globalVar = localVar + e0.externalVar;\n"
                    + "    break;\n" + "  case 2:\n" + "    int y = e1.externalVar2 + 10;\n" + "    break;\n" + "}\n"
                    + "return globalVar;")));
        
        // switch expression
        Assert.assertEquals(Arrays.asList("e0.prop1", "e1.prop2", "e2.prop3"),
            flatOutVarAttrs(express4Runner.getOutVarAttrs("int x = 2;\n" + "result = switch (x) {\n"
                + "  case 1 -> e0.prop1 + 10\n" + "  case 2 -> e1.prop2 * 2\n" + "  default -> e2.prop3\n" + "}")));
    }
    
    private List<String> flatOutVarAttrs(Set<List<String>> outVarAttrs) {
        return outVarAttrs.stream().map(l -> String.join(".", l)).sorted().collect(Collectors.toList());
    }
    
    @Test
    public void getOutFunctions() {
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        Set<String> outFuncNames = express4Runner.getOutFunctions("time('2025-09-8')+sum(1,sub(3,2))");
        Set<String> expectOutFuncNames = new HashSet<>();
        expectOutFuncNames.add("time");
        expectOutFuncNames.add("sum");
        expectOutFuncNames.add("sub");
        Assert.assertEquals(expectOutFuncNames, outFuncNames);
        
        Set<String> outFuncNamesExcludeDefined =
            express4Runner.getOutFunctions("function add(a,b) {a+b}\n add(1,2)+sub(3,1)");
        Assert.assertEquals(Collections.singleton("sub"), outFuncNamesExcludeDefined);
        
        Set<String> outFuncNamesMultiScope =
            express4Runner.getOutFunctions("function add(a,b) {\n function sub(a,b) { a-b }\n add(1,2)+sub(3,1) \n}\n");
        Assert.assertEquals(Collections.emptySet(), outFuncNamesMultiScope);
        
        Set<String> outFuncNamesMultiScope1 = express4Runner
            .getOutFunctions("function add(a,b) {\n function sub(a,b) { a-b }\n add(1,2)+sub(3,1) \n}\nsub(3,1)");
        Assert.assertEquals(Collections.singleton("sub"), outFuncNamesMultiScope1);
        
        Set<String> outFuncNamesRecur =
            express4Runner.getOutFunctions("function recur(a,b) {\n recur(1,2) \n}\nrecur(3,1)");
        Assert.assertEquals(Collections.emptySet(), outFuncNamesRecur);
        
        Set<String> outFuncNamesReorder = express4Runner.getOutFunctions("add(1,2); function add(a,b) {\n a+b \n}");
        Assert.assertEquals(Collections.emptySet(), outFuncNamesReorder);
    }
    
    @Test
    public void addOperatorTest() {
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        Object result = express4Runner.execute("'1.2'+'2.3'", new HashMap<>(), QLOptions.builder().cache(false).build())
            .getResult();
        assertEquals("1.22.3", result);
        boolean replaceResult = express4Runner.replaceDefaultOperator("+",
            (left, right) -> Double.parseDouble(left.get().toString()) + Double.parseDouble(right.get().toString()));
        assertTrue(replaceResult);
        Object result1 =
            express4Runner.execute("'1.2'+'2.3'", new HashMap<>(), QLOptions.builder().cache(false).build())
                .getResult();
        assertEquals(3.5d, result1);
        express4Runner.addOperator("join", (left, right) -> left.get().toString() + right.get().toString());
        Object result2 =
            express4Runner.execute("1.2 join 2", new HashMap<>(), QLOptions.builder().cache(false).build()).getResult();
        assertEquals("1.22", result2);
        
        express4Runner.addOperator(".*", (left, right) -> {
            String fieldName = (String)right.get();
            return ((List<Map<?, ?>>)left.get()).stream().map(m -> m.get(fieldName)).collect(Collectors.toList());
        }, QLPrecedences.GROUP);
        Object result3 =
            express4Runner.execute("[{a:1}, {a:5}].*a", new HashMap<>(), QLOptions.builder().cache(false).build())
                .getResult();
        List<Integer> expect = new ArrayList<>();
        expect.add(1);
        expect.add(5);
        assertEquals(expect, result3);
        
        Object result4 = express4Runner
            .execute("[{a:1}, {a:5}, {a:10}, {a:20}].*a[1:-1]", new HashMap<>(), QLOptions.DEFAULT_OPTIONS)
            .getResult();
        assertEquals(Arrays.asList(5, 10), result4);
        
        try {
            express4Runner.execute("[{a:1}, {a:5}].*'abc'", new HashMap<>(), QLOptions.builder().cache(false).build());
        }
        catch (QLRuntimeException e) {
            assertEquals("INVALID_ARGUMENT", e.getErrorCode());
            assertEquals("custom e test", e.getReason());
        }
    }
    
    @Test
    public void methodInvokeCauseTest() {
        Express4Runner express4Runner =
            new Express4Runner(InitOptions.builder().securityStrategy(QLSecurityStrategy.open()).build());
        try {
            express4Runner.execute("l = [];l.get(3)", new HashMap<>(), QLOptions.builder().cache(false).build());
        }
        catch (QLRuntimeException e) {
            assertTrue(e.getCause() instanceof IndexOutOfBoundsException);
        }
    }
    
    @Test
    public void emptyListCacheTest() {
        Express4Runner express4Runner =
            new Express4Runner(InitOptions.builder().securityStrategy(QLSecurityStrategy.open()).build());
        String content = "arr = []; arr.add(1); return arr;";
        for (int i = 0; i < 10; i++) {
            Object result =
                express4Runner.execute(content, new HashMap<>(), QLOptions.builder().cache(true).build()).getResult();
            assertEquals(1, ((List)result).size());
        }
    }
    
    @Test
    public void emptyMapCacheTest() {
        Express4Runner express4Runner =
            new Express4Runner(InitOptions.builder().securityStrategy(QLSecurityStrategy.open()).build());
        for (int i = 0; i < 10; i++) {
            String content = "m = {:}; m.put(k,'b'); return m;";
            Object result = express4Runner
                .execute(content, Collections.singletonMap("k", "k" + i), QLOptions.builder().cache(true).build())
                .getResult();
            assertEquals(1, ((Map)result).size());
        }
    }
    
    @Test
    public void innerFunctionExceptionTest() {
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        express4Runner.addFunction("testExp", () -> {
            throw new RuntimeException("inner test");
        });
        assertNotNull(express4Runner.getFunction("testExp"));
        try {
            express4Runner.execute("1+testExp()+10", new HashMap<>(), QLOptions.DEFAULT_OPTIONS);
        }
        catch (QLException e) {
            assertEquals("inner test", e.getCause().getMessage());
            assertEquals(
                "[Error INVOKE_FUNCTION_INNER_ERROR: exception from inner when invoking function 'testExp', error message: inner test]\n"
                    + "[Near: 1+testExp()+10]\n" + "         ^^^^^^^\n" + "[Line: 1, Column: 3]",
                e.getMessage());
            assertEquals(2, e.getPos());
        }
    }
    
    @Test
    public void avoidNullPointerTest() {
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        Object result = express4Runner
            .execute("'a '+${a}+aa('xxx')", new HashMap<>(), QLOptions.builder().avoidNullPointer(true).build())
            .getResult();
        assertEquals("a nullnull", result);
    }
    
    @Test
    public void avoidNullPointerMissingFieldTest() {
        MyDesk desk = new MyDesk();
        desk.setBook1("Thinking in Java");
        Map<String, Object> context = Collections.singletonMap("desk", desk);
        
        // with avoidNullPointer, accessing a non-existent field on a non-null object should return null
        Express4Runner runner =
            new Express4Runner(InitOptions.builder().securityStrategy(QLSecurityStrategy.open()).build());
        Object result =
            runner.execute("desk.nonExistentField", context, QLOptions.builder().avoidNullPointer(true).build())
                .getResult();
        assertNull(result);
        
        // chained access through a non-null object with a missing intermediate field should also return null
        Object chainedResult = runner
            .execute("desk.nonExistentField.anything", context, QLOptions.builder().avoidNullPointer(true).build())
            .getResult();
        assertNull(chainedResult);
        
        // without avoidNullPointer, accessing a non-existent field should still throw FIELD_NOT_FOUND
        try {
            runner.execute("desk.nonExistentField", context, QLOptions.DEFAULT_OPTIONS);
            fail("Expected FIELD_NOT_FOUND exception");
        }
        catch (QLException e) {
            assertEquals("FIELD_NOT_FOUND", e.getErrorCode());
        }
    }
    
    @Test
    public void atFunctionTest() {
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        express4Runner.addFunction("@", (String s) -> s + "," + s);
        Object result = express4Runner.execute("@('a')", new HashMap<>(), QLOptions.DEFAULT_OPTIONS).getResult();
        assertEquals("a,a", result);
    }
    
    @Test
    public void multilineStrNotCloseTest() {
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        try {
            express4Runner.execute("a=1;'aaa \n \n cccc", new HashMap<>(), QLOptions.DEFAULT_OPTIONS);
            fail("should throw");
        }
        catch (QLException e) {
            assertEquals("unterminated string literal", e.getReason());
        }
        
        try {
            express4Runner.execute("\"aaa \n cccc", new HashMap<>(), QLOptions.DEFAULT_OPTIONS);
            fail("should throw");
        }
        catch (QLException e) {
            assertEquals("unterminated string literal", e.getReason());
        }
    }
    
    @Test
    public void chineseCommaPropertyTest() {
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        Object result =
            express4Runner.execute("{'销售方地址、电话':'test'}.销售方地址、电话", new HashMap<>(), QLOptions.DEFAULT_OPTIONS)
                .getResult();
        assertEquals("test", result);
    }
    
    @Test
    public void stringEscapeTest() {
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        // "'\na
        Object result =
            express4Runner.execute("\"\\\"\"+'\\'\na'", new HashMap<>(), QLOptions.DEFAULT_OPTIONS).getResult();
        assertEquals("\"'\na", result);
    }
    
    @Test
    public void addMacroTest() {
        // tag::addMacro[]
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        express4Runner.addMacro("rename", "name='haha-'+name");
        Map<String, Object> context = Collections.singletonMap("name", "wuli");
        Object result = express4Runner.execute("rename", context, QLOptions.DEFAULT_OPTIONS).getResult();
        assertEquals("haha-wuli", result);
        
        // replace macro
        express4Runner.addOrReplaceMacro("rename", "name='huhu-'+name");
        Object result1 = express4Runner.execute("rename", context, QLOptions.DEFAULT_OPTIONS).getResult();
        assertEquals("huhu-wuli", result1);
        // end::addMacro[]
    }
    
    @Test
    public void dynamicVariableComplexTest() {
        // tag::dynamicVar[]
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        
        Map<String, Object> staticContext = new HashMap<>();
        staticContext.put("语文", 88);
        staticContext.put("数学", 99);
        staticContext.put("英语", 95);
        
        QLOptions defaultOptions = QLOptions.DEFAULT_OPTIONS;
        DynamicVariableContext dynamicContext =
            new DynamicVariableContext(express4Runner, staticContext, defaultOptions);
        dynamicContext.put("平均成绩", "(语文+数学+英语)/3.0");
        dynamicContext.put("是否优秀", "平均成绩>90");
        
        // dynamic var
        assertTrue((Boolean)express4Runner.execute("是否优秀", dynamicContext, defaultOptions).getResult());
        assertEquals(94,
            ((Number)express4Runner.execute("平均成绩", dynamicContext, defaultOptions).getResult()).intValue());
        // static var
        assertEquals(187,
            ((Number)express4Runner.execute("语文+数学", dynamicContext, defaultOptions).getResult()).intValue());
        // end::dynamicVar[]
    }
    
    public static class MyObj {
        public int a;
        
        public String b;
    }
    
    @Test
    public void executeWithObjContextTest() {
        // tag::executeWithObject[]
        MyObj myObj = new MyObj();
        myObj.a = 1;
        myObj.b = "test";
        
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        Object result = express4Runner.execute("a+b", myObj, QLOptions.DEFAULT_OPTIONS).getResult();
        assertEquals("1test", result);
        // end::executeWithObject[]
    }
    
    @Test
    public void qlAliasTest() {
        Express4Runner express4Runner =
            new Express4Runner(InitOptions.builder().securityStrategy(QLSecurityStrategy.open()).build());
        String[] exps = new String[] {"患者.birth", "1987-02-23", "患者.生日()", "1987-02-23", "患者.患者姓名", "老王", "患者.姓名", "老王",
            "患者.getBirth()==患者.出生年月()", "true", //方法注解
            "患者.生日()==患者.生日", "true", //get方法和字段名字一样是不冲突的
            "患者.患者姓名 + ' 今年 '+ 患者.获取年龄() +' 岁'", "老王 今年 34 岁", //任意方法的注解
            "患者.级别='低风险';return 患者.级别;", "低风险",};
        Person person = new Patient();
        person.setName("老王");
        person.setSex("男");
        person.setBirth("1987-02-23");
        for (int i = 0; i < exps.length; i += 2) {
            Object result =
                express4Runner.executeWithAliasObjects(exps[i], QLOptions.DEFAULT_OPTIONS, person).getResult();
            assertEquals(result.toString(), exps[i + 1]);
        }
    }
    
    @Test
    public void qlAliasDocTest() {
        // tag::qlAlias[]
        Order order = new Order();
        order.setOrderNum("OR123455");
        order.setAmount(100);
        
        User user = new User();
        user.setName("jack");
        user.setVip(true);
        
        // Calculate the Final Order Amount
        Express4Runner express4Runner =
            new Express4Runner(InitOptions.builder().securityStrategy(QLSecurityStrategy.open()).build());
        Number result = (Number)express4Runner
            .executeWithAliasObjects("用户.是vip? 订单.金额 * 0.8 : 订单.金额", QLOptions.DEFAULT_OPTIONS, order, user)
            .getResult();
        assertEquals(80, result.intValue());
        // end::qlAlias[]
    }
    
    @Test
    public void customComplexFunctionDocTest() {
        // tag::customComplexFunction[]
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        express4Runner.addFunction("hello", new HelloFunction());
        String resultJack = (String)express4Runner.execute("hello()",
            Collections.emptyMap(),
            // Additional information(tenant for example) can be brought into the custom function from outside via attachments
            QLOptions.builder().attachments(Collections.singletonMap("tenant", "jack")).build()).getResult();
        assertEquals("hello,jack", resultJack);
        String resultLucy =
            (String)express4Runner
                .execute("hello()",
                    Collections.emptyMap(),
                    QLOptions.builder().attachments(Collections.singletonMap("tenant", "lucy")).build())
                .getResult();
        assertEquals("hello,lucy", resultLucy);
        // end::customComplexFunction[]
    }
    
    @Test
    public void customSelectorTest() {
        // tag::customSelector[]
        Express4Runner express4Runner =
            new Express4Runner(InitOptions.builder().selectorStart("#[").selectorEnd("]").build());
        
        Map<String, Object> context = new HashMap<>();
        context.put("0", "World");
        
        QLResult result = express4Runner.execute("'Hello ' + #[0]", context, QLOptions.DEFAULT_OPTIONS);
        assertEquals("Hello World", result.getResult());
        // end::customSelector[]
    }
    
    @Test
    public void customSelectorWhenNoCloseTest() {
        Express4Runner express4Runner =
            new Express4Runner(InitOptions.builder().selectorStart("#[").selectorEnd("]").build());
        
        assertErrorCode(express4Runner, "'Hello ' + #[0grg", QLErrorCodes.SYNTAX_ERROR.name());
        assertErrorCode(express4Runner, "'Hello ' + ${pl}", QLErrorCodes.SYNTAX_ERROR.name());
    }
    
    @Test
    public void listGetWhenPreciseTest() {
        InitOptions initOptions = InitOptions.builder().securityStrategy(QLSecurityStrategy.open()).build();
        Express4Runner runner = new Express4Runner(initOptions);
        QLOptions qlOptions = QLOptions.builder().precise(true).cache(true).build();
        Map<String, Object> context = new HashMap<>();
        ArrayList<String> list = new ArrayList<>();
        list.add("a");
        list.add("b");
        context.put("list", list);
        QLResult result = runner.execute("list.get(list.size()-1);", context, qlOptions);
        assertEquals("b", result.getResult());
    }
    
    private void assertResultEquals(Express4Runner express4Runner, String script, Object expect) {
        assertResultPredicate(express4Runner, script, result -> Objects.equals(expect, result));
    }
    
    private void assertResultPredicate(Express4Runner express4Runner, String script, Predicate<Object> predicate) {
        Object result = express4Runner.execute(script, Collections.emptyMap(), QLOptions.DEFAULT_OPTIONS).getResult();
        assertTrue(script, predicate.test(result));
    }
    
    private void assertErrorCode(Express4Runner express4Runner, String script, String errCode) {
        try {
            express4Runner.execute(script, Collections.emptyMap(), QLOptions.DEFAULT_OPTIONS);
        }
        catch (QLException e) {
            assertEquals(errCode, e.getErrorCode());
        }
    }
    
    private void assertErrorCode(Express4Runner express4Runner, Map<String, Object> existMap, String script,
        String errCode) {
        try {
            express4Runner.execute(script, existMap, QLOptions.DEFAULT_OPTIONS);
            fail("no errCode:" + errCode);
        }
        catch (QLException e) {
            assertEquals(errCode, e.getErrorCode());
        }
    }
    
    /**
     * Tests for function call disable feature
     */
    @Test
    public void testDefaultAllowFunctionCall()
        throws Exception {
        // Create a runner
        Express4Runner runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        
        // Use default options (disableFunctionCalls = false)
        String scriptWithFunctionCall = "Math.max(1, 2)";
        
        // Should pass validation
        runner.check(scriptWithFunctionCall, CheckOptions.DEFAULT_OPTIONS);
    }
    
    @Test
    public void testDisableFunctionCalls() {
        // tag::disableFunctionCallsExample[]
        // Create a runner
        Express4Runner runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        
        // Create options with function calls disabled
        CheckOptions options = CheckOptions.builder().disableFunctionCalls(true).build();
        
        // Script with function call
        String scriptWithFunctionCall = "Math.max(1, 2)";
        
        // Use custom options to check script
        try {
            runner.check(scriptWithFunctionCall, options);
        }
        catch (QLSyntaxException e) {
            // Will throw exception as function calls are disabled
        }
        // end::disableFunctionCallsExample[]
        
        // Should throw QLSyntaxException
        QLSyntaxException exception = Assert.assertThrows(QLSyntaxException.class, () -> {
            runner.check(scriptWithFunctionCall, options);
        });
        
        // Verify exception message contains relevant information
        Assert.assertTrue(exception.getMessage().contains("Function calls are not allowed"));
    }
    
    @Test
    public void testDisableDifferentFunctionCallStyles() {
        // Create a runner
        Express4Runner runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        
        // Create options with function calls disabled
        CheckOptions options = CheckOptions.builder().disableFunctionCalls(true).build();
        
        // Test basic function call styles first
        String[] basicFunctionCallScripts = {"func()", // Basic function call
            "obj.method()" // Method call
        };
        
        // All should throw exception (don't check exact message for now)
        for (String script : basicFunctionCallScripts) {
            Assert.assertThrows(Exception.class, () -> {
                runner.check(script, options);
            });
        }
    }
    
    @Test
    public void testDisableFunctionCallsAllowOtherSyntax()
        throws Exception {
        // Create a runner
        Express4Runner runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        
        // Create options with function calls disabled
        CheckOptions options = CheckOptions.builder().disableFunctionCalls(true).build();
        
        // Scripts without function calls should still be allowed
        String[] validScripts = {"1 + 2", // Arithmetic expression
            "x = 5", // Assignment
            "x > 3 ? 'yes' : 'no'", // Ternary operator
            "{a: 1, b: 2}" // Map literal
        };
        
        // All should pass validation
        for (String script : validScripts) {
            runner.check(script, options);
        }
    }
    
    public static class MyStaticFunction {
        @QLFunction("_str_formate")
        public static String formateConfigCmd(String stringPattern, JSONObject params)
            throws Exception {
            return stringPattern;
        }
    }
    
    @Test
    public void qlStaticFunctionTest() {
        String script = "return formate(params);\n"
            + "function formate(params) {\n    return _str_formate(\"formate string\", params);\n}";
        JSONObject scriptParams = new JSONObject();
        scriptParams.put("params", new JSONObject());
        
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        express4Runner.addStaticFunction(MyStaticFunction.class);
        Object result = express4Runner.execute(script, scriptParams, QLOptions.DEFAULT_OPTIONS).getResult();
        Assert.assertEquals("formate string", result);
    }
    
    @Test
    public void specialTokensTest() {
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        Map<String, Object> context = new HashMap<>();
        context.put("薪资项目@A【a】", 100);
        context.put("薪资项目@B（b）", 1);
        Number result =
            (Number)express4Runner.execute("薪资项目@A【a】+ 薪资项目@B（b）", context, QLOptions.DEFAULT_OPTIONS).getResult();
        
        assertEquals(101, result.intValue());
    }
    
    @Test
    public void testSwitchMixedSyntaxError() {
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        String script = "x = 1\n" + "result = switch (x) {\n" + "    case 1: \"one\"\n" // traditional syntax
            + "    case 2 -> \"two\"\n" // expression syntax - should cause error
            + "    default -> \"other\"\n" + "}";
        
        try {
            Map<String, Object> context = new HashMap<>();
            express4Runner.execute(script, context, QLOptions.DEFAULT_OPTIONS);
            fail("Should throw QLSyntaxException for mixed switch syntax");
        }
        catch (QLSyntaxException e) {
            assertTrue(e.getMessage().contains("Cannot mix traditional switch syntax"));
        }
    }
    
    @Test
    public void listSpreadTest() {
        Express4Runner express4Runner =
            new Express4Runner(InitOptions.builder().securityStrategy(QLSecurityStrategy.open()).build());
        QLResult qlResult =
            express4Runner.execute("[[1,2],[],[3],[]]*.isEmpty()", Collections.emptyMap(), QLOptions.DEFAULT_OPTIONS);
        Assert.assertEquals(Arrays.asList(false, true, false, true), qlResult.getResult());
    }
    
    @Test
    public void importClsAliasTest() {
        // Test basic class alias import
        InitOptions initOptions = InitOptions.builder()
            .securityStrategy(QLSecurityStrategy.open())
            .addDefaultImport(Arrays.asList(ImportManager.importClsAlias(ArrayList.class, "MyList")))
            .build();
        Express4Runner express4Runner = new Express4Runner(initOptions);
        
        // Use alias to create instance
        QLResult result = express4Runner.execute("list = new MyList(); list.add(1); list.add(2); list.size()",
            Collections.emptyMap(),
            QLOptions.DEFAULT_OPTIONS);
        assertEquals(2, result.getResult());
        
        // Use alias to access static methods (if any)
        result = express4Runner.execute("MyList.class.getName()", Collections.emptyMap(), QLOptions.DEFAULT_OPTIONS);
        assertEquals("java.util.ArrayList", result.getResult());
    }
    
    @Test
    public void importClsAliasMultipleTest() {
        // Test multiple class aliases
        InitOptions initOptions = InitOptions.builder()
            .securityStrategy(QLSecurityStrategy.open())
            .addDefaultImport(Arrays.asList(ImportManager.importClsAlias(ArrayList.class, "MyList"),
                ImportManager.importClsAlias(HashMap.class, "MyMap")))
            .build();
        Express4Runner express4Runner = new Express4Runner(initOptions);
        
        // Use both aliases
        QLResult result =
            express4Runner.execute("list = new MyList(); list.add('a'); " + "map = new MyMap(); map.put('key', list); "
                + "map.get('key').get(0)", Collections.emptyMap(), QLOptions.DEFAULT_OPTIONS);
        assertEquals("a", result.getResult());
    }
    
    @Test
    public void importClsAliasObfuscationTest() {
        // tag::importClsAlias[]
        InitOptions initOptions = InitOptions.builder()
            .securityStrategy(QLSecurityStrategy.open())
            .addDefaultImport(Arrays.asList(ImportManager.importClsAlias(Aa.class, "User"),
                ImportManager.importClsAlias(Bb.class, "Order")))
            .build();
        Express4Runner express4Runner = new Express4Runner(initOptions);
        
        QLResult result = express4Runner
            .execute("user = new User(); user.name = 'jack'; " + "order = new Order(); order.amount = 100; "
                + "user.name + ':' + order.amount", Collections.emptyMap(), QLOptions.DEFAULT_OPTIONS);
        assertEquals("jack:100", result.getResult());
        // end::importClsAlias[]
    }
    
    @Test(expected = IllegalArgumentException.class)
    public void importClsAliasLowercaseAliasTest() {
        // Should throw IllegalArgumentException when alias starts with lowercase
        ImportManager.importClsAlias(ArrayList.class, "myList");
    }
    
    @Test
    public void defaultAndSwitchAsVariable() {
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        QLResult result = express4Runner
            .execute("default = 1\nswitch = 2;\ndefault+switch", Collections.emptyMap(), QLOptions.DEFAULT_OPTIONS);
        assertEquals(3, result.getResult());
    }
    
    @Test
    public void unicodeComparisonOperatorsTest() {
        // tag::unicodeComparisonOperators[]
        // Issue #414: support Unicode comparison operators ≠ (U+2260), ≥ (U+2265), ≤ (U+2264)
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        
        // Test ≠ (not equal)
        QLResult neqTrue = express4Runner.execute("1 ≠ 2", Collections.emptyMap(), QLOptions.DEFAULT_OPTIONS);
        assertEquals(true, neqTrue.getResult());
        QLResult neqFalse = express4Runner.execute("1 ≠ 1", Collections.emptyMap(), QLOptions.DEFAULT_OPTIONS);
        assertEquals(false, neqFalse.getResult());
        
        // Test ≥ (greater than or equal)
        QLResult geTrue = express4Runner.execute("2 ≥ 1", Collections.emptyMap(), QLOptions.DEFAULT_OPTIONS);
        assertEquals(true, geTrue.getResult());
        QLResult geEqual = express4Runner.execute("2 ≥ 2", Collections.emptyMap(), QLOptions.DEFAULT_OPTIONS);
        assertEquals(true, geEqual.getResult());
        QLResult geFalse = express4Runner.execute("1 ≥ 2", Collections.emptyMap(), QLOptions.DEFAULT_OPTIONS);
        assertEquals(false, geFalse.getResult());
        
        // Test ≤ (less than or equal)
        QLResult leTrue = express4Runner.execute("1 ≤ 2", Collections.emptyMap(), QLOptions.DEFAULT_OPTIONS);
        assertEquals(true, leTrue.getResult());
        QLResult leEqual = express4Runner.execute("2 ≤ 2", Collections.emptyMap(), QLOptions.DEFAULT_OPTIONS);
        assertEquals(true, leEqual.getResult());
        QLResult leFalse = express4Runner.execute("2 ≤ 1", Collections.emptyMap(), QLOptions.DEFAULT_OPTIONS);
        assertEquals(false, leFalse.getResult());
        
        // Test mixed with variables
        Map<String, Object> context = new HashMap<>();
        context.put("a", 5);
        context.put("b", 10);
        QLResult mixedResult = express4Runner.execute("a ≤ b && b ≥ a && a ≠ b", context, QLOptions.DEFAULT_OPTIONS);
        assertEquals(true, mixedResult.getResult());
        // end::unicodeComparisonOperators[]
    }
    
    @Test
    public void testLazyArgCustomFunction() {
        // tag::lazyArgCustomFunction[]
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        express4Runner.addFunction("IF", new LazyArgCustomFunction() {
            private static final int PARAM_LENGTH = 3;
            
            @Override
            public boolean isLazyArg(int argIndex) {
                return 1 == argIndex || 2 == argIndex;
            }
            
            @Override
            public Object call(QContext qContext, Parameters parameters) {
                if (parameters == null || parameters.size() != PARAM_LENGTH) {
                    throw new IllegalArgumentException("Invalid number of arguments");
                }
                Object v1 = call(parameters.getValue(0));
                if (!(v1 instanceof Boolean)) {
                    throw new IllegalArgumentException("Argument 1 must be a boolean");
                }
                if ((Boolean)v1) {
                    return call(parameters.getValue(1));
                }
                
                return call(parameters.getValue(2));
            }
            
            private Object call(Object obj) {
                if (obj instanceof QLambda) {
                    return ((QLambda)obj).get();
                }
                return obj;
            }
        });
        // end::lazyArgCustomFunction[]
        
        Map<String, Object> context = new HashMap<>();
        context.put("a", 10000);
        context.put("b", 0);
        
        // Should return 0 when b equals 0
        QLResult result = express4Runner.execute("IF(b == 0, 0, a / b)", context, QLOptions.DEFAULT_OPTIONS);
        assertEquals(0, result.getResult());
        
        // Should return 500 when c equals 20
        context.put("c", 20);
        QLResult result2 = express4Runner.execute("IF(c != 0, a / c, 0)", context, QLOptions.DEFAULT_OPTIONS);
        assertEquals(new BigDecimal("500"), result2.getResult());
        
        // Nested IF
        QLResult result3 = express4Runner.execute("IF(false, 0, IF(true, 1, 0))", context, QLOptions.DEFAULT_OPTIONS);
        assertEquals(1, result3.getResult());
        
        // Variable addition and subtraction
        context.put("base", 100);
        QLResult result4 = express4Runner.execute("IF(true, base + 1, base - 1)", context, QLOptions.DEFAULT_OPTIONS);
        assertEquals(101, result4.getResult());
        
        // Null
        context.put("a", null);
        QLResult result5 = express4Runner.execute("IF(true, a, b)", context, QLOptions.DEFAULT_OPTIONS);
        assertNull(result5.getResult());
        
        // Other
        express4Runner.check("IF(b == 0, 0, a / b)");
        Set<String> result6 = express4Runner.getOutFunctions("IF(b == 0, 0, a / b)");
        assertArrayEquals(new String[] {"IF"}, result6.toArray());
        Set<String> result7 = express4Runner.getOutVarNames("IF(b == 0, 0, a / b)");
        assertArrayEquals(new String[] {"a", "b"}, result7.toArray());
        QLResult result8 = express4Runner.execute("IF(false, 0, IF(true, IF(true, IF(true, IF(true, 1, 0), 0), 0), 0))",
            context,
            QLOptions.DEFAULT_OPTIONS);
        assertEquals(1, result8.getResult());
        QLResult result9 = express4Runner.execute("IF(true, 1, 0) + IF(true, 1, 0) + IF(false, IF(true, 1, 0), 0)",
            context,
            QLOptions.DEFAULT_OPTIONS);
        assertEquals(2, result9.getResult());
        QLResult result10 = express4Runner
            .execute("tmp=0; tmp++; if(tmp>0) then IF(true, 1, 0) else 0", context, QLOptions.DEFAULT_OPTIONS);
        assertEquals(1, result10.getResult());
        QLResult result11 = express4Runner
            .execute("function func(x){ x++; return x+b; } IF(true, func(0), 0)", context, QLOptions.DEFAULT_OPTIONS);
        assertEquals(1, result11.getResult());
        QLResult result12 = express4Runner
            .execute("func = (x) -> { x++; return x; } \nIF(true, func(0), 0)", context, QLOptions.DEFAULT_OPTIONS);
        assertEquals(1, result12.getResult());
        QLResult result13 =
            express4Runner.execute("true ? IF(false, {a}, {b}) : 0", context, QLOptions.DEFAULT_OPTIONS);
        assertEquals(0, result13.getResult());
        QLResult result14 = express4Runner.execute("true ? IF(true, {1}, {2}) : 0", context, QLOptions.DEFAULT_OPTIONS);
        assertEquals(1, result14.getResult());
    }
    
    @Test
    public void testLazyArgCustomFunctionNoArgs() {
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        express4Runner.addFunction("CURRENT_TIME", new LazyArgCustomFunction() {
            
            @Override
            public Object call(QContext qContext, Parameters parameters) {
                return System.currentTimeMillis();
            }
        });
        
        Map<String, Object> context = new HashMap<>();
        
        // Should return
        QLResult result = express4Runner.execute("CURRENT_TIME()", context, QLOptions.DEFAULT_OPTIONS);
        assertTrue((Long)result.getResult() > 0);
    }
    
    @Test
    public void testNewFilledInstanceWithNoDefaultConstructor() {
        Express4Runner express4Runner =
            new Express4Runner(InitOptions.builder().securityStrategy(QLSecurityStrategy.open()).build());
        
        try {
            express4Runner.execute("{'@class': 'com.alibaba.qlexpress4.inport.NoDefaultConstructor', 'name': 'test'}",
                new HashMap<>(),
                QLOptions.DEFAULT_OPTIONS);
            fail("Expected QLRuntimeException for class without no-arg constructor");
        }
        catch (QLRuntimeException e) {
            assertTrue("Expected NO_SUITABLE_CONSTRUCTOR error but got: " + e.getMessage(),
                e.getMessage().contains("no suitable constructor"));
        }
    }
    
    @Test
    public void testVarArgsMethodWithTooFewArgs() {
        Express4Runner express4Runner =
            new Express4Runner(InitOptions.builder().securityStrategy(QLSecurityStrategy.open()).build());
        
        // Calling a varargs method with fewer arguments than required parameters should
        // produce a meaningful error instead of ArrayIndexOutOfBoundsException
        try {
            express4Runner.execute("com.alibaba.qlexpress4.inport.VarArgsHelper.sum()",
                new HashMap<>(),
                QLOptions.DEFAULT_OPTIONS);
            fail("Expected QLRuntimeException for varargs method called with too few args");
        }
        catch (QLRuntimeException e) {
            // Should get a method-not-found or similar error, not ArrayIndexOutOfBoundsException
            assertFalse("Should not expose ArrayIndexOutOfBoundsException",
                e.getMessage().contains("ArrayIndexOutOfBounds"));
        }
        
        // Verify normal varargs calls still work correctly
        QLResult result1 = express4Runner.execute("com.alibaba.qlexpress4.inport.VarArgsHelper.sumAll()",
            new HashMap<>(),
            QLOptions.DEFAULT_OPTIONS);
        assertEquals(0, result1.getResult());
        
        QLResult result2 = express4Runner.execute("com.alibaba.qlexpress4.inport.VarArgsHelper.sumAll(1, 2, 3)",
            new HashMap<>(),
            QLOptions.DEFAULT_OPTIONS);
        assertEquals(6, result2.getResult());
        
        QLResult result3 = express4Runner.execute("com.alibaba.qlexpress4.inport.VarArgsHelper.sum(10, 1, 2, 3)",
            new HashMap<>(),
            QLOptions.DEFAULT_OPTIONS);
        assertEquals(16, result3.getResult());
        
        // Calling with exactly the minimum required args (no varargs items) should also work
        QLResult result4 = express4Runner
            .execute("com.alibaba.qlexpress4.inport.VarArgsHelper.sum(10)", new HashMap<>(), QLOptions.DEFAULT_OPTIONS);
        assertEquals(10, result4.getResult());
    }
    
    @Test
    public void testLessOp() {
        Express4Runner express4Runner =
            new Express4Runner(InitOptions.builder().securityStrategy(QLSecurityStrategy.open()).build());
        Map<String, Object> context = new HashMap<>();
        context.put("a", 1);
        context.put("b", 2);
        context.put("c", "c");
        context.put("y", new MetaClass(List.class));
        assertTrue((Boolean)express4Runner.execute("a < 2", context, QLOptions.DEFAULT_OPTIONS).getResult());
        assertFalse((Boolean)express4Runner.execute("c < \"a\"", context, QLOptions.DEFAULT_OPTIONS).getResult());
        assertTrue((Boolean)express4Runner.execute("a <> b", context, QLOptions.DEFAULT_OPTIONS).getResult());
        assertEquals(new ArrayList<>(),
            express4Runner.execute("List<Integer> x = new ArrayList<>(); x", context, QLOptions.DEFAULT_OPTIONS)
                .getResult());
        assertEquals(Boolean.FALSE,
            express4Runner.execute("List<> y;", context, QLOptions.DEFAULT_OPTIONS).getResult());
        
    }
    
    @Test
    public void compareTest() {
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        Map<String, Number> context = new HashMap<>();
        context.put("a", 10);
        assertEquals(false, express4Runner.execute("a < 3", context, QLOptions.DEFAULT_OPTIONS).getResult());
        assertEquals(false, express4Runner.execute("a <= 3", context, QLOptions.DEFAULT_OPTIONS).getResult());
        assertEquals(true, express4Runner.execute("a > 3", context, QLOptions.DEFAULT_OPTIONS).getResult());
        assertEquals(true, express4Runner.execute("a >= 3", context, QLOptions.DEFAULT_OPTIONS).getResult());
        assertEquals(false, express4Runner.execute("a == 3", context, QLOptions.DEFAULT_OPTIONS).getResult());
        assertEquals(true, express4Runner.execute("a != 3", context, QLOptions.DEFAULT_OPTIONS).getResult());
        assertEquals(true, express4Runner.execute("a <> 3", context, QLOptions.DEFAULT_OPTIONS).getResult());
    }
    
    @Test
    public void parseToDefinitionWithCacheInvalidScriptTest() {
        Express4Runner express4Runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        try {
            express4Runner.parseToDefinitionWithCache("invalid syntax @@#$");
            fail("Expected QLSyntaxException for invalid script");
        }
        catch (QLSyntaxException e) {
            // The exception should have meaningful error information
            assertNotNull(e.getMessage());
        }
    }
    
    @Test
    public void aliasShouldUseReplacedOperator() {
        Express4Runner runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        runner.replaceDefaultOperator(">", (left, right) -> ((Comparable)left.get()).compareTo(right.get()) >= 0);
        assertTrue(runner.addAlias("大于", ">"));
        
        Map<String, Object> context = new HashMap<>();
        context.put("a", 3);
        context.put("b", 3);
        
        assertEquals(true, runner.execute("a > b", context, QLOptions.DEFAULT_OPTIONS).getResult());
        assertEquals(true, runner.execute("a 大于 b", context, QLOptions.DEFAULT_OPTIONS).getResult());
        
        context.put("a", 2);
        assertEquals(false, runner.execute("a > b", context, QLOptions.DEFAULT_OPTIONS).getResult());
        assertEquals(false, runner.execute("a 大于 b", context, QLOptions.DEFAULT_OPTIONS).getResult());
    }
    
    /**
     * Regression: lexer must not greedily merge a binary-op char with a trailing
     * unary-prefix char (e.g. `*-`, `+-`, `/-`, `%-`) when the merged form is not
     * a registered custom operator. Covers the gap left by PR #475 (issue #473),
     * which only fixed `=`-prefixed cases such as `a=-1`.
     */
    @Test
    public void binaryOpFollowedByUnaryPrefixShouldNotMerge() {
        Express4Runner runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        assertEquals(-10, runner.execute("10*-1", new HashMap<>(), QLOptions.DEFAULT_OPTIONS).getResult());
        assertEquals(-5,
            ((Number)runner.execute("10/-2", new HashMap<>(), QLOptions.DEFAULT_OPTIONS).getResult()).intValue());
        assertEquals(1, runner.execute("10%-3", new HashMap<>(), QLOptions.DEFAULT_OPTIONS).getResult());
        assertEquals(2, runner.execute("5+-3", new HashMap<>(), QLOptions.DEFAULT_OPTIONS).getResult());
        assertEquals(10, runner.execute("10*+1", new HashMap<>(), QLOptions.DEFAULT_OPTIONS).getResult());
        assertEquals(-9, runner.execute("(1+2)*-3", new HashMap<>(), QLOptions.DEFAULT_OPTIONS).getResult());
        assertEquals(true, runner.execute("true && !false", new HashMap<>(), QLOptions.DEFAULT_OPTIONS).getResult());
    }
    
    /**
     * Regression: a registered multi-char custom operator must still be lexed as
     * one token even when its characters overlap with the unary-prefix set.
     */
    @Test
    public void registeredCustomOperatorShouldStillLexAsOneToken() {
        Express4Runner runner = new Express4Runner(InitOptions.DEFAULT_OPTIONS);
        // Register `*-` as a custom binary operator: left minus right.
        runner.addOperatorBiFunction("*-", (left, right) -> ((Number)left).intValue() - ((Number)right).intValue());
        // Without spaces: `*-` must be lexed as the registered operator, not split.
        assertEquals(7, runner.execute("10*-3", new HashMap<>(), QLOptions.DEFAULT_OPTIONS).getResult());
    }
}
