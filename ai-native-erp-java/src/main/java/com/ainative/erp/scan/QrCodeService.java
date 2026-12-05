package com.ainative.erp.scan;

import com.ainative.erp.common.AppError;
import com.ainative.erp.common.Maps;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.util.Base64;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 二维码码制与生成服务（扫码全流程管理基础设施）。
 *
 * <p>统一码制：{@code EAI:<TYPE>:<ID>[:<EXTRA>]}，例如：
 * <ul>
 *   <li>{@code EAI:PO:PO001} —— 采购订单</li>
 *   <li>{@code EAI:IQC:ILT001} —— 来料检验批</li>
 *   <li>{@code EAI:WO:WO001:OP10} —— 工单 + 工序</li>
 *   <li>{@code EAI:ITEM:RM01} —— 物料</li>
 *   <li>{@code EAI:LOC:LOC001} —— 库位</li>
 *   <li>{@code EAI:INS:INS001} —— 质检单</li>
 *   <li>{@code EAI:INB:INB001} —— 入库单</li>
 *   <li>{@code EAI:LOG:LOG001} —— 物流单</li>
 *   <li>{@code EAI:MISS:MISS001} —— 物料领用单</li>
 * </ul>
 * 二维码图片内容为可扫码跳转的 URL（内嵌 EAI 业务码），会直达单据页面：
 * {@code <base-url>/#/<pageKey>?open=<ID>&code=<EAI码>}；未映射类型回退到
 * {@code <base-url>/#/scan?code=<EAI码>}。base-url 由配置注入，解析时同时兼容纯 EAI 码、
 * URL 内嵌码、旧扫码枪文本码（{@code 产品ID|数量|方向[|批次]}）。</p>
 */
@Service
public class QrCodeService {

    public static final String PREFIX = "EAI";

    /** 二维码图片跳转地址前缀；本地默认 localhost，可由 qrcode.base-url 覆盖。 */
    @Value("${qrcode.base-url:http://localhost:5173}")
    private String baseUrl;

    /** 支持的业务类型 -> 中文名。 */
    private static final Map<String, String> TYPES = new LinkedHashMap<String, String>();
    static {
        TYPES.put("PO", "采购订单");
        TYPES.put("IQC", "来料检验批");
        TYPES.put("IPQC", "过程检验批");
        TYPES.put("FAI", "首件检验批");
        TYPES.put("OQC", "成品检验批");
        TYPES.put("LOT", "检验批");
        TYPES.put("WO", "生产工单");
        TYPES.put("ITEM", "物料");
        TYPES.put("LOC", "库位");
        TYPES.put("SO", "销售订单");
        TYPES.put("INS", "质检单");
        TYPES.put("INB", "入库单");
        TYPES.put("LOG", "物流单");
        TYPES.put("MISS", "物料领用单");
    }

    /** 四类单据 TYPE（用于扫码状态更新）。 */
    public static final String[] DOC_TYPES = {"INS", "INB", "LOG", "MISS"};

    /**
     * 业务类型 -> Web 前端 hash 路由页面 key（扫码后直达对应单据列表页）。
     * 未映射的类型回退到 scan 落地页。
     */
    private static final Map<String, String> PAGE_ROUTE = new LinkedHashMap<String, String>();
    static {
        PAGE_ROUTE.put("INS", "inventory-inspections");   // 质检单
        PAGE_ROUTE.put("INB", "inventory-inbounds");      // 入库单
        PAGE_ROUTE.put("LOG", "inventory-logistics");     // 物流单
        PAGE_ROUTE.put("MISS", "production-issues");      // 物料领用单
        PAGE_ROUTE.put("PO", "procurement-orders");       // 采购订单
        PAGE_ROUTE.put("WO", "production-workorders");    // 生产工单
        PAGE_ROUTE.put("SO", "sales-orders");             // 销售订单
        PAGE_ROUTE.put("ITEM", "inventory-stock");        // 物料/库存
        PAGE_ROUTE.put("LOC", "inventory-stock");         // 库位
    }

    /** 生成码文本。 */
    public String encode(String type, String id, String extra) {
        if (type == null || type.trim().isEmpty()) throw AppError.badRequest("二维码类型不能为空");
        if (id == null || id.trim().isEmpty()) throw AppError.badRequest("二维码业务ID不能为空");
        String t = type.trim().toUpperCase();
        if (!TYPES.containsKey(t)) throw AppError.badRequest("未知二维码类型：" + type);
        String base = PREFIX + ":" + t + ":" + id.trim();
        return extra == null || extra.trim().isEmpty() ? base : base + ":" + extra.trim();
    }

    /**
     * 把 EAI 业务码包装成可扫码跳转的 URL（内嵌业务码），直达对应单据页面。
     * base-url 由 qrcode.base-url 配置注入，例如：
     * http://192.168.0.107:5175/#/inventory-inspections?open=INS001&code=EAI%3AINS%3AINS001
     * 未映射类型回退到 scan 落地页：http://192.168.0.107:5175/#/scan?code=...
     */
    public String toUrl(String eaiCode) {
        String base = (baseUrl == null || baseUrl.trim().isEmpty())
                ? "http://localhost:5173" : baseUrl.trim().replaceAll("/+$", "");
        String encoded;
        try { encoded = URLEncoder.encode(eaiCode, "UTF-8"); }
        catch (Exception e) { encoded = eaiCode; }
        // 解析 EAI 码的 type/id，映射到目标页面
        String page = "scan";
        String openId = "";
        if (eaiCode != null && eaiCode.startsWith(PREFIX + ":")) {
            String[] parts = eaiCode.split(":", 4);
            if (parts.length >= 3) {
                String type = parts[1].toUpperCase();
                openId = parts[2];
                String mapped = PAGE_ROUTE.get(type);
                if (mapped != null) page = mapped;
            }
        }
        if (!openId.isEmpty()) {
            String encId;
            try { encId = URLEncoder.encode(openId, "UTF-8"); }
            catch (Exception e) { encId = openId; }
            return base + "/#/" + page + "?open=" + encId + "&code=" + encoded;
        }
        return base + "/#/" + page + "?code=" + encoded;
    }

    /** 生成单据二维码：返回业务码、跳转 URL 与 PNG Data URI。 */
    public Map<String, Object> generateDocQrcode(String type, String id, int size) {
        String eai = encode(type, id, null);
        String url = toUrl(eai);
        String page = PAGE_ROUTE.get(type == null ? "" : type.trim().toUpperCase());
        return Maps.of("type", type, "id", id, "text", eai, "url", url,
                "page", page == null ? "scan" : page, "image", generatePng(url, size));
    }

    /** 解析码文本（二维码 URL / EAI 码 / 旧条码），返回结构。 */
    public Map<String, Object> parse(String raw) {
        if (raw == null || raw.trim().isEmpty()) throw AppError.badRequest("扫码内容不能为空");
        String code = raw.trim();
        // 二维码 URL：提取 code 参数后再按 EAI 解析（兼容手机扫码直接扫 URL）
        if (code.startsWith("http://") || code.startsWith("https://")) {
            String eai = extractQueryParam(code, "code");
            if (eai == null || eai.trim().isEmpty()) {
                throw AppError.badRequest("二维码链接缺少 code 参数：" + code);
            }
            try { eai = URLDecoder.decode(eai, "UTF-8"); } catch (Exception ignored) { }
            code = eai.trim();
        }
        // 新二维码码制
        if (code.startsWith(PREFIX + ":")) {
            String[] parts = code.split(":", 4);
            if (parts.length < 3) throw AppError.badRequest("二维码格式错误：" + code);
            String type = parts[1].toUpperCase();
            String id = parts[2];
            String extra = parts.length > 3 ? parts[3] : "";
            return Maps.of("format", "EAI", "type", type, "type_name",
                    TYPES.containsKey(type) ? TYPES.get(type) : type,
                    "id", id, "extra", extra, "raw", code,
                    "known_type", TYPES.containsKey(type));
        }
        // 兼容旧扫码枪文本码：产品ID|数量|方向[|批次]
        if (code.contains("|")) {
            String[] parts = code.split("\\|", -1);
            String itemId = parts.length > 0 ? parts[0] : code;
            int qty = parts.length > 1 ? parseInt(parts[1], 1) : 1;
            String direction = parts.length > 2 ? parts[2] : "in";
            String batch = parts.length > 3 ? parts[3] : "";
            return Maps.of("format", "LEGACY", "type", "ITEM", "type_name", "物料(旧条码)",
                    "id", itemId, "qty", qty, "direction", direction, "batch_no", batch,
                    "raw", code, "known_type", true);
        }
        // 裸码：默认按物料处理
        return Maps.of("format", "RAW", "type", "ITEM", "type_name", "物料(裸码)",
                "id", code, "qty", 1, "direction", "in", "raw", code, "known_type", true);
    }

    /** 生成二维码 PNG，返回 Data URI（data:image/png;base64,...）。 */
    public String generatePng(String text, int size) {
        if (text == null || text.trim().isEmpty()) throw AppError.badRequest("二维码内容不能为空");
        int s = size <= 0 ? 240 : Math.min(800, size);
        try {
            Map<EncodeHintType, Object> hints = new EnumMap<EncodeHintType, Object>(EncodeHintType.class);
            hints.put(EncodeHintType.CHARACTER_SET, "UTF-8");
            hints.put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M);
            hints.put(EncodeHintType.MARGIN, 1);
            QRCodeWriter writer = new QRCodeWriter();
            BitMatrix matrix = writer.encode(text, BarcodeFormat.QR_CODE, s, s, hints);
            BufferedImage image = MatrixToImageWriter.toBufferedImage(matrix);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(image, "png", out);
            return "data:image/png;base64," + Base64.getEncoder().encodeToString(out.toByteArray());
        } catch (WriterException e) {
            throw AppError.badRequest("二维码生成失败：" + e.getMessage());
        } catch (IOException e) {
            throw AppError.badRequest("二维码输出失败：" + e.getMessage());
        }
    }

    /** 类型目录。 */
    public Map<String, String> types() {
        return new LinkedHashMap<String, String>(TYPES);
    }

    /** 从 URL 中提取查询参数值（兼容 #/path?a=b 与 ?a=b 两种形式）。 */
    private static String extractQueryParam(String url, String name) {
        int q = url.indexOf('?');
        if (q < 0) return null;
        String query = url.substring(q + 1);
        for (String pair : query.split("&")) {
            int eq = pair.indexOf('=');
            if (eq < 0) continue;
            if (name.equals(pair.substring(0, eq).trim())) return pair.substring(eq + 1);
        }
        return null;
    }

    private static int parseInt(String s, int def) {
        try { return Integer.parseInt(s.trim()); } catch (Exception e) { return def; }
    }
}
