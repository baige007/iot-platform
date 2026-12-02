package com.iot.auth.controller;

import com.iot.auth.dto.AuthDto;
import com.iot.auth.service.CaptchaService;
import com.iot.common.api.R;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 滑块验证码接口。
 *
 * @author iot-platform
 */
@RestController
@RequestMapping("/api/v1/auth/captcha")
public class CaptchaController {

    private final CaptchaService captchaService;

    public CaptchaController(CaptchaService captchaService) {
        this.captchaService = captchaService;
    }

    /**
     * 获取一张新验证码。
     *
     * <p>GET 而不是 POST：这是幂等的「取一张图」，刷新页面、重试都能直接调，
     * 不需要考虑请求体。
     */
    @GetMapping
    public R<AuthDto.CaptchaResponse> captcha() {
        return R.ok(captchaService.generate());
    }

    /**
     * 提交滑块落点，通过后返回一次性 ticket。
     */
    @PostMapping("/verify")
    public R<AuthDto.CaptchaTicket> verify(@Valid @RequestBody AuthDto.CaptchaVerifyRequest request) {
        return R.ok(captchaService.verify(request));
    }
}
