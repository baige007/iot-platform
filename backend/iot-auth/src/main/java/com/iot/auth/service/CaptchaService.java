package com.iot.auth.service;

import com.iot.common.constant.RedisKeys;
import com.iot.auth.dto.AuthDto;
import com.iot.common.api.ResultCode;
import com.iot.common.exception.BizException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

/**
 * 滑块验证码服务。
 *
 * <p>交互流程：
 * <ol>
 *   <li>{@code GET /captcha} → 服务端画一张带缺口的背景图 + 一张拼图块，
 *       把缺口真实 x 坐标存 Redis（不返回给前端）；</li>
 *   <li>用户拖动拼图块，前端把落点 x 回传；</li>
 *   <li>服务端与 Redis 里的真值比对，误差在容差内则发放一次性 ticket；</li>
 *   <li>登录接口必须携带 ticket，且 ticket 用一次即销毁。</li>
 * </ol>
 *
 * <h3>为什么不用图片文字验证码</h3>
 * 文字验证码对 OCR 的抵抗力已经很弱，而滑块需要模拟「拖动轨迹 + 精确对齐」，
 * 攻击成本高得多；而且它的用户体验明显更好——这是题目的参考图采用滑块的原因。
 *
 * <h3>安全上的两个细节</h3>
 * <ol>
 *   <li>正确答案存在服务端，前端拿不到，无法直接读取；</li>
 *   <li>ticket 一次性消费（Redis DEL 的返回值判断），防止重放同一个 ticket 刷登录接口。</li>
 * </ol>
 *
 * @author iot-platform
 */
@Service
public class CaptchaService {

    private static final Logger log = LoggerFactory.getLogger(CaptchaService.class);

    /** 画布尺寸 */
    private static final int CANVAS_WIDTH = 320;
    private static final int CANVAS_HEIGHT = 120;

    /** 拼图块尺寸 */
    private static final int PIECE_SIZE = 52;

    /** 拼图块的纵向位置，滑块只做水平拖动，所以 y 固定 */
    private static final int PIECE_Y = 24;

    /** 缺口左侧留白，避免拼图块贴边时看起来像没缺口 */
    private static final int MIN_X = 100;

    private final StringRedisTemplate redis;

    private final long ttlSeconds;

    private final int tolerance;

    public CaptchaService(StringRedisTemplate redis,
                          @Value("${iot.captcha.ttl-seconds:180}") long ttlSeconds,
                          @Value("${iot.captcha.tolerance:6}") int tolerance) {
        this.redis = redis;
        this.ttlSeconds = ttlSeconds;
        this.tolerance = tolerance;
    }

    /**
     * 生成一张新的验证码。
     *
     * @return 含背景图与拼图块（均为 data URI）
     */
    public AuthDto.CaptchaResponse generate() {
        String captchaId = UUID.randomUUID().toString().replace("-", "");
        int answerX = ThreadLocalRandom.current().nextInt(
                MIN_X, CANVAS_WIDTH - PIECE_SIZE - 6);

        BufferedImage canvas = drawBackground();
        BufferedImage piece = cutPiece(canvas, answerX, PIECE_Y);
        drawHole(canvas, answerX, PIECE_Y);

        redis.opsForValue().set(RedisKeys.captcha(captchaId), String.valueOf(answerX),
                ttlSeconds, TimeUnit.SECONDS);

        return new AuthDto.CaptchaResponse(
                captchaId,
                toDataUri(canvas),
                toDataUri(piece),
                PIECE_SIZE,
                PIECE_SIZE,
                CANVAS_WIDTH,
                CANVAS_HEIGHT);
    }

    /**
     * 校验滑块落点。
     *
     * @param request 含 captchaId 与实际落点 x
     * @return 一次性 ticket
     */
    public AuthDto.CaptchaTicket verify(AuthDto.CaptchaVerifyRequest request) {
        String key = RedisKeys.captcha(request.getCaptchaId());
        String answer = redis.opsForValue().get(key);
        if (answer == null) {
            // 已过期或 id 不存在，两种情况对前端是同一种处理：重新拉一张
            throw new BizException(ResultCode.CAPTCHA_INVALID, "验证码已过期，请刷新");
        }
        // 无论对错都先删掉，防止同一个 id 被反复试错（暴力对齐 320 个像素）
        redis.delete(key);

        int expected = Integer.parseInt(answer);
        if (Math.abs(request.getX() - expected) > tolerance) {
            log.debug("滑块校验失败：期望 {} 实际 {} 容差 {}", expected, request.getX(), tolerance);
            throw new BizException(ResultCode.CAPTCHA_INVALID);
        }

        // 拖动过快通常是脚本，正常人手拖 320 像素不可能低于 150ms
        if (request.getDuration() > 0 && request.getDuration() < 150) {
            log.warn("疑似脚本拖动：duration={}ms", request.getDuration());
            throw new BizException(ResultCode.CAPTCHA_INVALID, "操作过快，请重试");
        }

        String ticket = UUID.randomUUID().toString().replace("-", "");
        redis.opsForValue().set(RedisKeys.captchaTicket(ticket), "1", 5, TimeUnit.MINUTES);
        return new AuthDto.CaptchaTicket(ticket, 300);
    }

    /**
     * 消费 ticket。返回 false 表示无效或已被用过。
     *
     * @param ticket 凭据
     */
    public boolean consumeTicket(String ticket) {
        if (ticket == null || ticket.isBlank()) {
            return false;
        }
        // DEL 返回是否删除成功，true 表示本次是唯一一次成功消费
        // 注意：Spring Data Redis 3.x 中单 key 的 delete 返回 Boolean（旧版本是 Long）
        Boolean deleted = redis.delete(RedisKeys.captchaTicket(ticket));
        return Boolean.TRUE.equals(deleted);
    }

    /* ==================== 绘图 ==================== */

    private BufferedImage drawBackground() {
        BufferedImage img = new BufferedImage(CANVAS_WIDTH, CANVAS_HEIGHT, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

        // 渐变底色，模拟参考图里那种浅色城市剪影的观感
        g.setPaint(new GradientPaint(0, 0, new Color(0xE8F1FB),
                CANVAS_WIDTH, CANVAS_HEIGHT, new Color(0xBFD8F0)));
        g.fillRect(0, 0, CANVAS_WIDTH, CANVAS_HEIGHT);

        // 随机建筑剪影，让每次生成的图都不一样，避免被截图复用
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        for (int i = 0; i < 14; i++) {
            int w = rnd.nextInt(18, 46);
            int h = rnd.nextInt(28, 90);
            int x = rnd.nextInt(0, CANVAS_WIDTH - w);
            int y = CANVAS_HEIGHT - h;
            g.setColor(new Color(0x9FBFDD));
            g.fillRect(x, y, w, h);
            g.setColor(new Color(0xFFFFFF, true));
        }

        // 干扰线
        for (int i = 0; i < 6; i++) {
            g.setColor(new Color(255, 255, 255, 90));
            g.setStroke(new BasicStroke(1.2f));
            g.drawLine(rnd.nextInt(CANVAS_WIDTH), rnd.nextInt(CANVAS_HEIGHT),
                    rnd.nextInt(CANVAS_WIDTH), rnd.nextInt(CANVAS_HEIGHT));
        }

        // 水印文案，顺便验证中文字体渲染是否正常
        g.setColor(new Color(0x185FA5));
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 15));
        g.drawString("城市管理物联网中心", 10, CANVAS_HEIGHT - 10);

        g.dispose();
        return img;
    }

    private BufferedImage cutPiece(BufferedImage source, int x, int y) {
        BufferedImage piece = new BufferedImage(PIECE_SIZE, PIECE_SIZE, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = piece.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        // 圆角裁剪，视觉上更像真实拼图
        g.setClip(new RoundRectangle2D.Float(0, 0, PIECE_SIZE, PIECE_SIZE, 12, 12));
        g.drawImage(source.getSubimage(x, y, PIECE_SIZE, PIECE_SIZE), 0, 0, null);
        // 白色描边，让拼图块在任何背景上都可见
        g.setClip(null);
        g.setComposite(AlphaComposite.SrcOver);
        g.setColor(Color.WHITE);
        g.setStroke(new BasicStroke(1.5f));
        g.draw(new RoundRectangle2D.Float(0.75f, 0.75f, PIECE_SIZE - 1.5f, PIECE_SIZE - 1.5f, 12, 12));
        g.dispose();
        return piece;
    }

    private void drawHole(BufferedImage canvas, int x, int y) {
        Graphics2D g = canvas.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(new Color(0, 0, 0, 110));
        g.fill(new RoundRectangle2D.Float(x, y, PIECE_SIZE, PIECE_SIZE, 12, 12));
        g.setColor(new Color(255, 255, 255, 200));
        g.setStroke(new BasicStroke(1.5f));
        g.draw(new RoundRectangle2D.Float(x + 0.75f, y + 0.75f, PIECE_SIZE - 1.5f, PIECE_SIZE - 1.5f, 12, 12));
        g.dispose();
    }

    private String toDataUri(BufferedImage img) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            ImageIO.write(img, "png", out);
            return "data:image/png;base64," + Base64.getEncoder().encodeToString(out.toByteArray());
        } catch (IOException e) {
            throw new BizException(ResultCode.SYSTEM_ERROR, "验证码图片生成失败", e);
        }
    }
}
