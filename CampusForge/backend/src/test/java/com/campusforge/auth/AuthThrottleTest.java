package com.campusforge.auth;

import com.campusforge.api.ApiException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

class AuthThrottleTest {
    @Test
    void rejectsAnAdditionalRequestWhileBothWorkersAreBusy() throws Exception {
        var throttle = new AuthThrottle();
        var entered = new CountDownLatch(2);
        var finish = new CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var first = workers.submit(() -> throttle.withPasswordWork(() -> waitForRelease(entered, finish)));
            var second = workers.submit(() -> throttle.withPasswordWork(() -> waitForRelease(entered, finish)));
            try {
                assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
                assertThatExceptionOfType(ApiException.class)
                    .isThrownBy(() -> throttle.withPasswordWork(() -> "unexpected"))
                    .withMessage("Sign-in and registration are busy. Try again shortly.");
            } finally {
                finish.countDown();
            }
            assertThat(first.get(5, TimeUnit.SECONDS)).isTrue();
            assertThat(second.get(5, TimeUnit.SECONDS)).isTrue();
            assertThat(throttle.withPasswordWork(() -> "ok")).isEqualTo("ok");
        }
    }

    @Test
    void releasesTheWorkerWhenTheOperationFails() {
        var throttle = new AuthThrottle();
        for (int attempt = 0; attempt < 3; attempt++) {
            assertThatExceptionOfType(IllegalStateException.class)
                .isThrownBy(() -> throttle.withPasswordWork(() -> { throw new IllegalStateException("failed"); }));
        }
        assertThat(throttle.withPasswordWork(() -> "ok")).isEqualTo("ok");
    }

    private static boolean waitForRelease(CountDownLatch entered, CountDownLatch finish) {
        entered.countDown();
        try {
            return finish.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        }
    }
}
