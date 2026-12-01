package xyz.mlxkj.gbqlog.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import xyz.mlxkj.gbqlog.common.BizException;
import xyz.mlxkj.gbqlog.config.AppProperties;

import javax.crypto.Cipher;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.util.Base64;

/**
 * 传输层 RSA 加密。前端用公钥加密密码，后端私钥解密，避免明文口令出现在请求体中。
 * 生产环境可通过 GBQLOG_RSA_PRIVATE_KEY 固定私钥（PKCS#8 Base64），保证多实例一致；
 * 未配置时启动生成临时密钥对。
 */
@Slf4j
@Service
public class RsaService {

    private final AppProperties props;
    private PrivateKey privateKey;
    private String publicKeyPem;

    public RsaService(AppProperties props) {
        this.props = props;
        init();
    }

    private void init() {
        try {
            String configured = props.getAuth().getRsaPrivateKey();
            if (configured != null && !configured.isBlank()) {
                byte[] der = Base64.getDecoder().decode(configured.trim());
                privateKey = KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(der));
                RSAPrivateCrtKey crt = (RSAPrivateCrtKey) privateKey;
                PublicKey publicKey = KeyFactory.getInstance("RSA")
                        .generatePublic(new RSAPublicKeySpec(crt.getModulus(), crt.getPublicExponent()));
                publicKeyPem = toPem(publicKey.getEncoded());
                log.info("已加载配置的 RSA 密钥对");
            } else {
                KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
                generator.initialize(2048);
                KeyPair pair = generator.generateKeyPair();
                privateKey = pair.getPrivate();
                publicKeyPem = toPem(pair.getPublic().getEncoded());
                log.info("未配置固定 RSA 私钥，已生成临时密钥（重启后前端需重新获取公钥）");
            }
        } catch (Exception e) {
            throw new IllegalStateException("RSA 初始化失败", e);
        }
    }

    private String toPem(byte[] der) {
        String base64 = Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII)).encodeToString(der);
        return "-----BEGIN PUBLIC KEY-----\n" + base64 + "\n-----END PUBLIC KEY-----\n";
    }

    public String publicKeyPem() {
        return props.getAuth().isRsaEnabled() ? publicKeyPem : null;
    }

    public String decrypt(String cipherText) {
        if (cipherText == null) {
            return null;
        }
        try {
            Cipher cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding");
            cipher.init(Cipher.DECRYPT_MODE, privateKey);
            byte[] plain = cipher.doFinal(Base64.getDecoder().decode(cipherText));
            return new String(plain, StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new BizException(400, "密码解密失败，请刷新页面后重试");
        }
    }

    public String maybeDecrypt(String value, boolean encrypted) {
        if (!props.getAuth().isRsaEnabled() || !encrypted) {
            return value;
        }
        return decrypt(value);
    }
}
