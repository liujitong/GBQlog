package xyz.mlxkj.gbqlog.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import xyz.mlxkj.gbqlog.common.BizException;
import xyz.mlxkj.gbqlog.domain.entity.QslImage;
import xyz.mlxkj.gbqlog.mapper.QslImageMapper;
import xyz.mlxkj.gbqlog.util.Texts;

import java.util.List;
import java.util.Locale;

/** QSL 卡片图片库：按编号管理卡面图，寄卡时选编号即可复用。 */
@Service
@RequiredArgsConstructor
public class QslImageService {

    private final QslImageMapper mapper;

    public List<QslImage> list(String keyword) {
        var w = Wrappers.<QslImage>lambdaQuery();
        if (Texts.hasText(keyword)) {
            String k = keyword.trim();
            w.and(q -> q.like(QslImage::getCode, k)
                    .or().like(QslImage::getName, k)
                    .or().like(QslImage::getNote, k));
        }
        return mapper.selectList(w.orderByDesc(QslImage::getCode));
    }

    public QslImage byCode(String code) {
        if (!Texts.hasText(code)) {
            return null;
        }
        return mapper.selectOne(Wrappers.<QslImage>lambdaQuery()
                .eq(QslImage::getCode, code.trim()).last("LIMIT 1"));
    }

    @Transactional
    public QslImage create(String code, String name, String imageUrl, String note) {
        String c = normalizeCode(code);
        if (c == null) {
            throw new BizException(400, "卡片编号不能为空");
        }
        if (!Texts.hasText(imageUrl)) {
            throw new BizException(400, "图片地址不能为空");
        }
        if (byCode(c) != null) {
            throw new BizException(400, "卡片编号 " + c + " 已存在");
        }
        QslImage img = new QslImage();
        img.setCode(c);
        img.setName(Texts.hasText(name) ? name.trim() : c);
        img.setImageUrl(imageUrl.trim());
        img.setNote(note);
        mapper.insert(img);
        return img;
    }

    @Transactional
    public QslImage update(Long id, String code, String name, String imageUrl, String note) {
        QslImage img = mapper.selectById(id);
        if (img == null) {
            throw BizException.notFound("QSL 卡片图片");
        }
        if (Texts.hasText(code)) {
            String c = normalizeCode(code);
            QslImage other = byCode(c);
            if (other != null && !other.getId().equals(id)) {
                throw new BizException(400, "卡片编号 " + c + " 已被占用");
            }
            img.setCode(c);
        }
        if (name != null) {
            img.setName(Texts.hasText(name) ? name.trim() : img.getCode());
        }
        if (Texts.hasText(imageUrl)) {
            img.setImageUrl(imageUrl.trim());
        }
        if (note != null) {
            img.setNote(note);
        }
        mapper.updateById(img);
        return img;
    }

    @Transactional
    public void delete(Long id) {
        mapper.deleteById(id);
    }

    private static String normalizeCode(String code) {
        if (!Texts.hasText(code)) {
            return null;
        }
        String c = code.trim().toUpperCase(Locale.ROOT);
        return c.length() > 64 ? c.substring(0, 64) : c;
    }
}