package xyz.mlxkj.gbqlog.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import xyz.mlxkj.gbqlog.common.BizException;
import xyz.mlxkj.gbqlog.domain.entity.EqslTemplate;
import xyz.mlxkj.gbqlog.domain.entity.Qso;
import xyz.mlxkj.gbqlog.domain.entity.QslCard;
import xyz.mlxkj.gbqlog.mapper.EqslTemplateMapper;
import xyz.mlxkj.gbqlog.mapper.QsoMapper;
import xyz.mlxkj.gbqlog.mapper.QslCardMapper;
import xyz.mlxkj.gbqlog.mapper.StationMapper;
import xyz.mlxkj.gbqlog.security.AuthUser;
import xyz.mlxkj.gbqlog.util.Times;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/** 电子 QSL：图片模板 CRUD + 邮件发送 + 生成 DIG 寄出卡。 */
@Service
@RequiredArgsConstructor
public class QslEmailService {

    private static final int MAX_IMAGE_BYTES = 5 * 1024 * 1024;
    private static final Random RANDOM = new Random();

    private final EqslTemplateMapper templateMapper;
    private final QsoMapper qsoMapper;
    private final QslCardMapper cardMapper;
    private final StationMapper stationMapper;
    private final AccessService accessService;
    private final MailTemplateService mailTemplateService;
    private final MailService mailService;
    private final QsoTokenService tokenService;
    private final AuditService auditService;
    private final QslImageService imageService;
    private final xyz.mlxkj.gbqlog.config.AppProperties props;

    public List<EqslTemplate> templates(AuthUser user) {
        return templateMapper.selectList(Wrappers.<EqslTemplate>lambdaQuery()
                .eq(!user.isAdmin(), EqslTemplate::getOwnerUserId, user.id())
                .orderByDesc(EqslTemplate::getId));
    }

    @Transactional
    public EqslTemplate saveTemplate(Long id, Map<String, String> body, AuthUser user) {
        String name = body.getOrDefault("name", "").trim();
        if (name.isEmpty()) {
            throw new BizException(400, "模板名称不能为空");
        }
        EqslTemplate t = id == null ? new EqslTemplate() : templateMapper.selectById(id);
        if (t == null) {
            throw BizException.notFound("图片模板");
        }
        if (id != null && !user.isAdmin() && !user.id().equals(t.getOwnerUserId())) {
            throw BizException.forbidden("无权修改该模板");
        }
        t.setName(name);
        String bg = body.get("backgroundUrl");
        if (bg != null && !bg.isBlank()) imageService.validateUrlForWrite(bg.trim());
        t.setBackgroundUrl(bg);
        t.setConfigJson(body.get("configJson"));
        if (id == null) {
            t.setOwnerUserId(user.id());
            t.setCreatedAt(Times.now());
        }
        t.setUpdatedAt(Times.now());
        if (id == null) {
            templateMapper.insert(t);
        } else {
            templateMapper.updateById(t);
        }
        return t;
    }

    @Transactional
    public void deleteTemplate(Long id, AuthUser user) {
        EqslTemplate t = templateMapper.selectById(id);
        if (t == null) {
            return;
        }
        if (!user.isAdmin() && !user.id().equals(t.getOwnerUserId())) {
            throw BizException.forbidden("无权删除该模板");
        }
        templateMapper.deleteById(id);
    }

    public String uploadBackground(org.springframework.web.multipart.MultipartFile file) {
        return imageService.saveUpload(file);
    }

    @Transactional
    public Map<String, Object> send(Map<String, String> req, AuthUser user) {
        Long qsoId;
        try {
            qsoId = req.get("qsoId") == null || req.get("qsoId").isBlank()
                    ? null : Long.valueOf(req.get("qsoId").trim());
        } catch (NumberFormatException e) {
            throw new BizException(400, "QSO 参数不正确");
        }
        String to = req.getOrDefault("to", "").trim();
        if (qsoId == null || to.isEmpty() || !to.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) {
            throw new BizException(400, "请选择 QSO 并填写正确的对方邮箱");
        }
        Qso qso = qsoMapper.selectById(qsoId);
        if (qso == null || Boolean.TRUE.equals(qso.getDeleted())) {
            throw BizException.notFound("通联记录");
        }
        accessService.requireWrite(qso.getLogbookId(), user);
        if (accessService.OPERATOR.equals(accessService.role(qso.getLogbookId(), user))
                && !user.id().equals(qso.getOperatorUserId())) {
            throw BizException.forbidden("只能发送自己录入通联的电子 QSL");
        }
        // 发送前先锁定所用模板背景图：模板没背景图或图片失效时明确阻止，避免发出无卡面电子卡。
        EqslTemplate faceTemplate = resolveSendTemplate(req.get("templateId"), user);
        if (faceTemplate == null || faceTemplate.getBackgroundUrl() == null
                || faceTemplate.getBackgroundUrl().isBlank()) {
            throw new BizException(400, "当前电子 QSL 模板未设置背景图，请先到「电子 QSL → 图片模板」上传背景照片");
        }
        imageService.validateUrlForWrite(faceTemplate.getBackgroundUrl());
        DecodedImage image = decodeImage(req.get("imageBase64"));
        String qslNo = "DIG" + Long.toString(System.currentTimeMillis(), 36).toUpperCase(Locale.ROOT)
                + String.format("%02d", RANDOM.nextInt(100));
        String safeCall = qso.getCallsign() == null ? "" : qso.getCallsign().replaceAll("[^A-Za-z0-9_-]", "");
        String attachmentName = "QSL_" + qslNo + (safeCall.isEmpty() ? "" : "_" + safeCall) + "." + image.ext();
        Map<String, String> vars = new LinkedHashMap<>();
        vars.put("qsoCallsign", nvl(qso.getCallsign()));
        vars.put("qsoName", nvl(qso.getName()));
        vars.put("qsoEmail", nvl(qso.getEmail()));
        vars.put("qsoDate", qso.getQsoTimeUtc() == null ? "" : qso.getQsoTimeUtc().toLocalDate().toString());
        vars.put("qsoTimeUtc", qso.getQsoTimeUtc() == null ? "" : qso.getQsoTimeUtc().toString().replace('T', ' ') + " UTC");
        vars.put("qsoFreqMhz", qso.getFreqMhz() == null ? "" : qso.getFreqMhz().stripTrailingZeros().toPlainString());
        vars.put("qsoBand", nvl(qso.getBand()));
        vars.put("qsoMode", nvl(qso.getMode()));
        vars.put("qsoSubmode", nvl(qso.getSubmode()));
        vars.put("qsoTxPower", qso.getTxPower() == null ? "" : qso.getTxPower().stripTrailingZeros().toPlainString() + " W");
        vars.put("qsoRstSent", nvl(qso.getRstSent()));
        vars.put("qsoRstRecv", nvl(qso.getRstRecv()));
        vars.put("qsoQth", nvl(qso.getQth()));
        vars.put("qsoGrid", nvl(qso.getGrid()));
        vars.put("qsoCountry", nvl(qso.getCountry()));
        vars.put("qsoState", nvl(qso.getState()));
        vars.put("qsoCont", nvl(qso.getCont()));
        vars.put("qsoCqZone", qso.getCqz() == null ? "" : String.valueOf(qso.getCqz()));
        vars.put("qsoItuZone", qso.getItuz() == null ? "" : String.valueOf(qso.getItuz()));
        vars.put("qsoIota", nvl(qso.getIota()));
        vars.put("qsoSota", nvl(qso.getSotaRef()));
        vars.put("qsoPota", nvl(qso.getPotaRef()));
        vars.put("qsoPropMode", nvl(qso.getPropMode()));
        vars.put("qsoSatName", nvl(qso.getSatName()));
        vars.put("qsoSatMode", nvl(qso.getSatMode()));
        vars.put("qsoQslVia", nvl(qso.getQslVia()));
        vars.put("qsoQslSent", nvl(qso.getQslSent()));
        vars.put("qsoQslRcvd", nvl(qso.getQslRcvd()));
        vars.put("qsoNote", nvl(qso.getRemark()));
        vars.put("qslCardNo", qslNo);
        vars.put("qslFileName", attachmentName);
        String base = props.getPublicBaseUrl() == null ? "" : props.getPublicBaseUrl().trim();
        while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
        vars.put("confirmUrl", base + "/public/qso/" + tokenService.create(qsoId));
        xyz.mlxkj.gbqlog.domain.entity.Station st = qso.getStationId() == null ? null
                : stationMapper.selectById(qso.getStationId());
        vars.put("stationCallsign", st == null ? qso.getStationCallsign() : nvl(st.getCallsign()));
        vars.put("stationName", st == null ? "" : nvl(st.getName()));
        vars.put("stationQth", st == null ? "" : nvl(st.getQth()));
        vars.put("stationGrid", st == null ? "" : nvl(st.getGrid()));
        vars.put("operatorCallsign", qso.getStationCallsign());
        vars.put("customNote", "");
        MailTemplateService.Rendered rendered = mailTemplateService.render("eqsl",
                req.getOrDefault("lang", "zh"), vars);
        // 电子 QSL 卡片作为图片附件随信发送；正文只保留文字与附件说明，不再内嵌 cid 卡片图。
        mailService.sendHtmlWithAttachment(to, rendered.subject(), rendered.body(),
                image.bytes(), attachmentName, image.contentType());

        QslCard card = new QslCard();
        card.setQslNo(qslNo);
        card.setLogbookId(qso.getLogbookId());
        card.setQsoId(qsoId);
        card.setDirection("OUT");
        card.setStatus("SIGNED");
        // 电子卡：image_code 保持 NULL，image_url 固定为所用模板 background_url，并记录模板 id。
        card.setImageCode(null);
        card.setImageUrl(faceTemplate.getBackgroundUrl().trim());
        card.setEqslTemplateId(faceTemplate.getId());
        card.setContactCallsign(qso.getCallsign());
        card.setOperatorUserId(user.id());
        card.setQslVia("E");
        card.setEmailTo(to);
        card.setEmailSentAt(Times.now());
        card.setEmailBounced(false);
        card.setSentAt(Times.now());
        card.setSignedAt(Times.now());
        card.setSignedBy(to);
        card.setNote("电子 QSL 邮件发送至 " + to);
        cardMapper.insert(card);

        qso.setQslSent("Y");
        qso.setQslSentVia("E");
        qso.setQslSentDate(Times.today());
        if (qso.getSignedAt() == null) {
            qso.setSignedAt(card.getSignedAt());
        }
        qsoMapper.updateById(qso);
        auditService.log("EQSL_SEND", "qsl_card", card.getId(),
                qso.getCallsign() + " → " + to + " (" + qslNo + ")");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("cardId", card.getId());
        out.put("qslNo", qslNo);
        out.put("to", to);
        out.put("subject", rendered.subject());
        out.put("attachment", attachmentName);
        return out;
    }

    private static String nvl(String s) {
        return s == null ? "" : s;
    }

    private EqslTemplate resolveSendTemplate(String templateId, AuthUser user) {
        if (templateId != null && !templateId.isBlank()) {
            try {
                EqslTemplate t = templateMapper.selectById(Long.valueOf(templateId.trim()));
                if (t != null && (t.getOwnerUserId() == null || user.isAdmin()
                        || t.getOwnerUserId().equals(user.id()))) {
                    return t;
                }
            } catch (NumberFormatException ignore) {
                // 交给下面统一的错误提示
            }
        }
        // 客户端没传或模板失效时，取当前账号最近一个带背景图的模板，保证发出的卡有卡面。
        List<EqslTemplate> list = templates(user);
        for (EqslTemplate t : list) {
            if (t.getBackgroundUrl() != null && !t.getBackgroundUrl().isBlank()) return t;
        }
        return list.isEmpty() ? null : list.get(0);
    }

    /** 电子 QSL 图片：字节、MIME 类型与附件扩展名。 */
    private record DecodedImage(byte[] bytes, String contentType, String ext) {
    }

    private DecodedImage decodeImage(String data) {
        if (data == null || data.isBlank()) {
            throw new BizException(400, "缺少电子 QSL 图片");
        }
        String raw = data.trim();
        String contentType = "image/png";
        String ext = "png";
        int comma = raw.indexOf(',');
        if (raw.startsWith("data:")) {
            int semi = raw.indexOf(';');
            String mime = semi > 5 ? raw.substring(5, semi).trim().toLowerCase(Locale.ROOT) : "";
            if ("image/jpeg".equals(mime) || "image/jpg".equals(mime)) {
                contentType = "image/jpeg";
                ext = "jpg";
            } else if ("image/webp".equals(mime)) {
                contentType = "image/webp";
                ext = "webp";
            } else if ("image/png".equals(mime)) {
                contentType = "image/png";
                ext = "png";
            }
            if (comma > 0) {
                raw = raw.substring(comma + 1);
            }
        }
        try {
            byte[] bytes = Base64.getDecoder().decode(raw);
            if (bytes.length > MAX_IMAGE_BYTES) {
                throw new BizException(400, "电子 QSL 图片不能超过 5MB");
            }
            return new DecodedImage(bytes, contentType, ext);
        } catch (IllegalArgumentException e) {
            throw new BizException(400, "电子 QSL 图片格式不正确");
        }
    }
}
