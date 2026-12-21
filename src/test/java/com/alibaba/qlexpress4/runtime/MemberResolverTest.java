package com.alibaba.qlexpress4.runtime;

import org.junit.Test;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import static org.junit.Assert.*;

/**
 * Author: DQinYuan
 */
public class MemberResolverTest {
    
    public static class HelloMemberResolver {
        
        public HelloMemberResolver(Number i) {
            
        }
        
        public HelloMemberResolver(long i) {
            
        }
        
        public HelloMemberResolver(Long i, Runnable runnable) {
            
        }
        
        public HelloMemberResolver(long i, Runnable runnable) {
            
        }
    }
    
    @Test
    public void prefersListOverObjectInEitherOrder() {
        Class<?>[] args = {ArrayList.class};
        Class<?>[] broad = {Object.class};
        Class<?>[] narrow = {List.class};
        assertEquals(Integer.valueOf(1), MemberResolver.resolveBestMatch(new Class[][] {broad, narrow}, args));
        assertEquals(Integer.valueOf(0), MemberResolver.resolveBestMatch(new Class[][] {narrow, broad}, args));
    }

    @Test
    public void keepsFirstMatchWhenNeitherSignatureIsMoreSpecific() {
        Class<?>[] args = {ArrayList.class, ArrayList.class};
        Class<?>[][] candidates = {{Object.class, List.class}, {List.class, Object.class}};
        assertEquals(Integer.valueOf(0), MemberResolver.resolveBestMatch(candidates, args));
    }

    @Test
    public void resolveConstructorTest() {
        Constructor<?> constructor =
            MemberResolver.resolveConstructor(HelloMemberResolver.class, new Class[] {Integer.class});
        assertEquals(long.class, constructor.getParameterTypes()[0]);
        
        Constructor<?> constructor1 =
            MemberResolver.resolveConstructor(HelloMemberResolver.class, new Class[] {Long.class, QLambda.class});
        assertEquals(Runnable.class, constructor1.getParameterTypes()[1]);
    }
    
    @Test
    public void resolvePriorityTest() {
        int result = MemberResolver.resolvePriority(new Class[] {boolean.class}, new Class[] {Boolean.class});
        assertEquals(MemberResolver.MatchPriority.UNBOX.priority, result);
        
        int result1 = MemberResolver.resolvePriority(new Class[] {}, new Class[] {});
        assertEquals(MemberResolver.MatchPriority.EQUAL.priority, result1);
    }
    
    @Test
    public void resolveStreamTest() {
        IMethod result = MemberResolver
            .resolveMethod(new ArrayList().stream().getClass(), "filter", new Class[] {Predicate.class}, false, false);
        assertNotNull(result);
    }
}