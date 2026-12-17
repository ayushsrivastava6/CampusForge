package com.campusforge.auth;

import com.campusforge.api.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Semaphore;
import java.util.function.Supplier;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
class AuthThrottle implements WebMvcConfigurer {
    private final Semaphore passwordWorkers = new Semaphore(2);
    private final Map<String, Integer> requestsByAddress = new HashMap<>();
    private long minute = Long.MIN_VALUE;
    private int totalRequests;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new HandlerInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
                if ("POST".equals(request.getMethod())) {
                    checkRate(request.getRemoteAddr(), response);
                }
                return true;
            }
        }).addPathPatterns("/api/v1/auth/register", "/api/v1/auth/login");
    }

    <T> T withPasswordWork(Supplier<T> operation) {
        if (!passwordWorkers.tryAcquire()) {
            throw new ApiException(429, "AUTH_BUSY", "Sign-in and registration are busy. Try again shortly.");
        }
        try {
            return operation.get();
        } finally {
            passwordWorkers.release();
        }
    }

    private synchronized void checkRate(String address, HttpServletResponse response) {
        long seconds = System.currentTimeMillis() / 1000;
        long currentMinute = seconds / 60;
        if (minute != currentMinute) {
            minute = currentMinute;
            totalRequests = 0;
            requestsByAddress.clear();
        }
        if (totalRequests >= 120 || requestsByAddress.getOrDefault(address, 0) >= 12) {
            response.setHeader("Retry-After", Long.toString(60 - seconds % 60));
            throw new ApiException(429, "TOO_MANY_ATTEMPTS", "Too many attempts. Try again in a minute.");
        }
        totalRequests++;
        requestsByAddress.merge(address, 1, Integer::sum);
    }
}
