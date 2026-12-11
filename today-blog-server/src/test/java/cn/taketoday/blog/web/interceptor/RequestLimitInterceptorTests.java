/*
 * Copyright 2017 - 2026 the original author or authors.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see [https://www.gnu.org/licenses/]
 */

package cn.taketoday.blog.web.interceptor;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import cn.taketoday.blog.config.BloggerIdentityResolver;
import cn.taketoday.blog.model.Blogger;
import cn.taketoday.blog.problem.CommonProblems;
import cn.taketoday.blog.problem.ProblemException;
import infra.http.HttpStatus;
import infra.test.util.ReflectionTestUtils;
import infra.web.InterceptorChain;
import infra.web.ServerHttpExchange;
import infra.web.handler.method.HandlerMethod;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 验证限流拦截器的配额、时间窗口和放行规则。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/11
 */
class RequestLimitInterceptorTests {

  private static final Instant START = Instant.parse("2026-01-01T00:00:00Z");

  private static final String REMOTE_IP = "192.0.2.10";

  private static final String OTHER_REMOTE_IP = "192.0.2.11";

  private static final Object HANDLER_RESULT = new Object();

  private final BloggerIdentityResolver identities = mock(BloggerIdentityResolver.class);

  private final RequestLimitInterceptor interceptor = new RequestLimitInterceptor(identities);

  private final Clock clock = mock(Clock.class);

  private Instant now = START;

  @BeforeEach
  void setUpClock() {
    when(clock.instant()).thenAnswer(invocation -> now);
    interceptor.setClock(clock);
  }

  @Test
  void passesThroughWhenHandlerIsNotAHandlerMethod() throws Exception {
    assertAllowed(mock(ServerHttpExchange.class), new Object());
    verifyNoInteractions(identities);
  }

  @Test
  void passesThroughWhenNeitherMethodNorClassHasAnAnnotation() throws Exception {
    var request = requestFrom(REMOTE_IP);
    var handler = new HandlerMethod(new Endpoints(), "unlimited");

    assertAllowed(request, handler);
    assertAllowed(request, handler);
    verifyNoInteractions(identities);
  }

  @Test
  void usesClassAnnotationWhenMethodHasNone() throws Exception {
    var request = requestFrom(REMOTE_IP);
    var handler = new HandlerMethod(new ClassLimitedEndpoints(), "inheritedLimit");

    assertAllowed(request, handler);
    assertRejected(request, handler, "class limit");
  }

  @Test
  void methodAnnotationOverridesClassLimitAndDefaultDetail() throws Exception {
    interceptor.setDefaultErrorMessage("default limit");
    var request = requestFrom(REMOTE_IP);
    var handler = new HandlerMethod(new ClassLimitedEndpoints(), "overriddenLimit");

    assertAllowed(request, handler);
    assertAllowed(request, handler);
    assertRejected(request, handler, "method limit");
  }

  @Test
  void usesConfiguredDefaultDetailWhenAnnotationOmitsIt() throws Exception {
    interceptor.setDefaultErrorMessage("try again later");
    var request = requestFrom(REMOTE_IP);
    var handler = new HandlerMethod(new Endpoints(), "shortWindow");

    assertAllowed(request, handler);
    assertRejected(request, handler, "try again later");
  }

  @Test
  void replenishesTheWholeQuotaOnlyAfterTheFixedWindowEnds() throws Exception {
    var request = requestFrom(REMOTE_IP);
    var handler = new HandlerMethod(new Endpoints(), "twoRequests");

    assertAllowed(request, handler);
    now = START.plusMillis(249);
    assertAllowed(request, handler);
    assertRejected(request, handler, null);

    now = START.plusMillis(250);
    assertRejected(request, handler, null);

    now = now.plusNanos(1);
    assertAllowed(request, handler);
    assertAllowed(request, handler);
    assertRejected(request, handler, null);
  }

  @Test
  void separatesQuotasByRemoteIpAndHandlerMethod() throws Exception {
    var first = requestFrom(REMOTE_IP);
    var second = requestFrom(OTHER_REMOTE_IP);
    var endpoints = new Endpoints();
    var firstMethod = new HandlerMethod(endpoints, "shortWindow");
    var secondMethod = new HandlerMethod(endpoints, "longWindow");

    assertAllowed(first, firstMethod);
    assertRejected(first, firstMethod, null);
    assertAllowed(second, firstMethod);
    assertAllowed(first, secondMethod);
    assertRejected(second, firstMethod, null);
    assertRejected(first, secondMethod, null);
  }

  @Test
  void ordinaryEndpointsUseTheForwardedClientAddress() throws Exception {
    var first = requestFrom(REMOTE_IP, "198.51.100.1, 192.0.2.20");
    var sameClient = requestFrom(OTHER_REMOTE_IP, "198.51.100.1, 192.0.2.21");
    var otherClient = requestFrom(REMOTE_IP, "198.51.100.2, 192.0.2.20");
    var handler = new HandlerMethod(new Endpoints(), "shortWindow");

    assertAllowed(first, handler);
    assertRejected(sameClient, handler, null);
    assertAllowed(otherClient, handler);
  }

  @Test
  void loggedInBloggerBypassesOrdinaryLimitWithoutConsumingAnonymousQuota() throws Exception {
    var loggedIn = requestFrom(REMOTE_IP);
    var anonymous = requestFrom(REMOTE_IP);
    var handler = new HandlerMethod(new Endpoints(), "shortWindow");
    when(identities.getLoggedInBlogger(loggedIn)).thenReturn(new Blogger(42));

    assertAllowed(loggedIn, handler);
    assertAllowed(loggedIn, handler);
    assertAllowed(anonymous, handler);
    assertRejected(anonymous, handler, null);
    assertAllowed(loggedIn, handler);
  }

  @Test
  void authenticationEndpointsAlwaysLimitByConnectionIpWithoutResolvingIdentity() throws Exception {
    var first = requestFrom(REMOTE_IP, "198.51.100.1");
    var sameConnectionIp = requestFrom(REMOTE_IP, "198.51.100.2");
    var otherConnectionIp = requestFrom(OTHER_REMOTE_IP, "198.51.100.1");
    var handler = new HandlerMethod(new Endpoints(), "authentication");
    when(identities.getLoggedInBlogger(sameConnectionIp)).thenReturn(new Blogger(42));

    assertAllowed(first, handler);
    assertRejected(sameConnectionIp, handler, null);
    assertAllowed(otherConnectionIp, handler);
    verifyNoInteractions(identities);
  }

  @Test
  void periodicallyRemovesExpiredEntriesForOtherKeys() throws Exception {
    var request = requestFrom(REMOTE_IP);
    var endpoints = new Endpoints();
    var shortWindow = new HandlerMethod(endpoints, "shortWindow");
    var longWindow = new HandlerMethod(endpoints, "longWindow");
    assertAllowed(request, shortWindow);
    assertAllowed(request, longWindow);

    // 有缓存条目时重新设置时钟，将下一次扫描时间对齐到测试时钟。
    interceptor.setClock(clock);

    now = START.plusSeconds(9);
    assertRejected(request, longWindow, null);
    assertThat(requestCache()).hasSize(2);

    now = START.plusSeconds(11);
    assertRejected(request, longWindow, null);
    assertThat(requestCache()).hasSize(1);
    assertAllowed(request, shortWindow);
  }

  @Test
  void changingClockImmediatelyRemovesOnlyExpiredEntries() throws Exception {
    var request = requestFrom(REMOTE_IP);
    var endpoints = new Endpoints();
    var shortWindow = new HandlerMethod(endpoints, "shortWindow");
    var longWindow = new HandlerMethod(endpoints, "longWindow");
    assertAllowed(request, shortWindow);
    assertAllowed(request, longWindow);

    interceptor.setClock(Clock.fixed(START.plusSeconds(2), ZoneOffset.UTC));

    assertThat(requestCache()).hasSize(1);
    assertRejected(request, longWindow, null);
    assertAllowed(request, shortWindow);
  }

  @Test
  void enforcesTheQuotaWhenRequestsArriveConcurrently() throws Exception {
    int requestCount = 12;
    var handler = new HandlerMethod(new Endpoints(), "twoRequests");
    var ready = new CountDownLatch(requestCount);
    var start = new CountDownLatch(1);
    var executor = Executors.newFixedThreadPool(requestCount);
    try {
      var results = new ArrayList<Future<Boolean>>(requestCount);
      for (int i = 0; i < requestCount; i++) {
        var request = requestFrom(REMOTE_IP);
        var chain = new RecordingChain(handler);
        results.add(executor.submit(() -> {
          ready.countDown();
          assertThat(start.await(10, TimeUnit.SECONDS)).isTrue();
          try {
            assertThat(interceptor.intercept(request, chain)).isSameAs(HANDLER_RESULT);
            assertThat(chain.invokedWith).isSameAs(request);
            return true;
          }
          catch (ProblemException ex) {
            assertRateLimitProblem(ex, null);
            assertThat(chain.invokedWith).isNull();
            return false;
          }
        }));
      }

      assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
      start.countDown();

      var outcomes = new ArrayList<Boolean>(requestCount);
      for (var result : results) {
        outcomes.add(result.get(10, TimeUnit.SECONDS));
      }
      assertThat(outcomes).filteredOn(Boolean.TRUE::equals).hasSize(2);
      assertThat(outcomes).filteredOn(Boolean.FALSE::equals).hasSize(requestCount - 2);
    }
    finally {
      executor.shutdownNow();
    }
  }

  @Test
  void rejectsNullClockAndDefaultErrorMessage() {
    assertThatIllegalArgumentException().isThrownBy(() -> interceptor.setClock(null));
    assertThatIllegalArgumentException().isThrownBy(() -> interceptor.setDefaultErrorMessage(null));
  }

  @ParameterizedTest
  @ValueSource(ints = { 0, -1 })
  void rejectsNonPositiveCacheSizes(int maxCacheSize) {
    assertThatIllegalArgumentException().isThrownBy(() -> interceptor.setMaxCacheSize(maxCacheSize));
  }

  private void assertAllowed(ServerHttpExchange request, Object handler) throws Exception {
    var chain = new RecordingChain(handler);
    assertThat(interceptor.intercept(request, chain)).isSameAs(HANDLER_RESULT);
    assertThat(chain.invokedWith).isSameAs(request);
  }

  private void assertRejected(ServerHttpExchange request, HandlerMethod handler, @Nullable String detail) {
    var chain = new RecordingChain(handler);
    assertThatExceptionOfType(ProblemException.class)
            .isThrownBy(() -> interceptor.intercept(request, chain))
            .satisfies(problem -> assertRateLimitProblem(problem, detail));
    assertThat(chain.invokedWith).isNull();
  }

  private static void assertRateLimitProblem(ProblemException problem, @Nullable String detail) {
    assertThat(problem.getProblem()).isSameAs(CommonProblems.RATE_LIMIT_EXCEEDED);
    assertThat(problem.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
    assertThat(problem.getDetail()).isEqualTo(detail);
  }

  private Map<?, ?> requestCache() {
    return (Map<?, ?>) ReflectionTestUtils.getField(interceptor, "requestLimitCache");
  }

  private static ServerHttpExchange requestFrom(String ip) {
    var request = mock(ServerHttpExchange.class);
    when(request.getRemoteIp()).thenReturn(ip);
    return request;
  }

  private static ServerHttpExchange requestFrom(String ip, String forwardedFor) {
    var request = requestFrom(ip);
    when(request.getHeader("X-Forwarded-For")).thenReturn(forwardedFor);
    return request;
  }

  private static final class RecordingChain extends InterceptorChain {

    private @Nullable ServerHttpExchange invokedWith;

    RecordingChain(Object handler) {
      super(List.of(), handler);
    }

    @Override
    protected Object invokeHandler(ServerHttpExchange exchange, Object handler) {
      invokedWith = exchange;
      return HANDLER_RESULT;
    }
  }

  private static final class Endpoints {

    public void unlimited() {
    }

    @RequestLimit
    public void shortWindow() {
    }

    @RequestLimit(timeout = 1, unit = TimeUnit.MINUTES)
    public void longWindow() {
    }

    @RequestLimit(count = 2, timeout = 250, unit = TimeUnit.MILLISECONDS)
    public void twoRequests() {
    }

    @RequestLimit(authentication = true)
    public void authentication() {
    }
  }

  @RequestLimit(errorMessage = "class limit")
  private static final class ClassLimitedEndpoints {

    public void inheritedLimit() {
    }

    @RequestLimit(count = 2, errorMessage = "method limit")
    public void overriddenLimit() {
    }
  }
}
