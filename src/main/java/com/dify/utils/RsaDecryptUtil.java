package com.dify.utils;

import com.dify.model.Tenant;
import com.dify.repository.TenantRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import org.bouncycastle.crypto.InvalidCipherTextException;
import org.bouncycastle.crypto.engines.AESEngine;
import org.bouncycastle.crypto.modes.EAXBlockCipher;
import org.bouncycastle.crypto.params.AEADParameters;
import org.bouncycastle.crypto.params.KeyParameter;

import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;

/**
 * RSA 解密工具，对应 Python libs/rsa.py
 * 支持 HYBRID（RSA + AES/GCM）和纯 RSA 两种模式
 */
@Component
public class RsaDecryptUtil {

    private static final Logger log = LoggerFactory.getLogger(RsaDecryptUtil.class);
    private static final byte[] PREFIX_HYBRID = "HYBRID:".getBytes(StandardCharsets.UTF_8);

    private final TenantRepository tenantRepository;

    public RsaDecryptUtil(TenantRepository tenantRepository) {
        this.tenantRepository = tenantRepository;
    }

    /**
     * 解密加密字段（对应 Python decrypt 函数）
     */
    public String decrypt(String encryptedText, UUID tenantId) throws Exception {
        if (encryptedText == null || encryptedText.isEmpty()) {
            return encryptedText;
        }

        PrivateKey privateKey = getPrivateKey(tenantId);
        byte[] encryptedBytes = Base64.getDecoder().decode(encryptedText);

        return decryptWithPrivateKey(encryptedBytes, privateKey);
    }

    /**
     * 从数据库获取私钥（对应 Python get_decrypt_decoding）
     */
    private PrivateKey getPrivateKey(UUID tenantId) throws Exception {
        Optional<Tenant> tenantOpt = tenantRepository.findById(tenantId);
        if (tenantOpt.isEmpty() || tenantOpt.get().getEncryptPrivateKey() == null) {
            throw new IllegalStateException("租户私钥不存在: " + tenantId);
        }

        String pemContent = tenantOpt.get().getEncryptPrivateKey();
        boolean isPKCS1 = pemContent.contains("BEGIN RSA PRIVATE KEY");
        
        String privateKeyPem = pemContent
                .replace("-----BEGIN RSA PRIVATE KEY-----", "")
                .replace("-----END RSA PRIVATE KEY-----", "")
                .replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "")
                .replaceAll("\\s", "");

        byte[] keyBytes = Base64.getDecoder().decode(privateKeyPem);
        
        if (isPKCS1) {
            keyBytes = convertPKCS1ToPKCS8(keyBytes);
        }
        
        PKCS8EncodedKeySpec spec = new PKCS8EncodedKeySpec(keyBytes);
        KeyFactory kf = KeyFactory.getInstance("RSA");
        return kf.generatePrivate(spec);
    }

    /**
     * 将 PKCS#1 格式转换为 PKCS#8 格式
     * PKCS#1: RSA PRIVATE KEY（Python Crypto 默认）
     * PKCS#8: PRIVATE KEY（Java 标准）
     */
    private byte[] convertPKCS1ToPKCS8(byte[] pkcs1Bytes) {
        int pkcs1Length = pkcs1Bytes.length;
        int totalLength = pkcs1Length + 22;
        byte[] pkcs8Header = new byte[] {
            0x30, (byte) 0x82, (byte) ((totalLength >> 8) & 0xff), (byte) (totalLength & 0xff),
            0x2, 0x1, 0x0,
            0x30, 0xD, 0x6, 0x9, 0x2A, (byte) 0x86, 0x48, (byte) 0x86, (byte) 0xF7, 0xD, 0x1, 0x1, 0x1, 0x5, 0x0,
            0x4, (byte) 0x82, (byte) ((pkcs1Length >> 8) & 0xff), (byte) (pkcs1Length & 0xff)
        };
        byte[] pkcs8Bytes = new byte[pkcs8Header.length + pkcs1Length];
        System.arraycopy(pkcs8Header, 0, pkcs8Bytes, 0, pkcs8Header.length);
        System.arraycopy(pkcs1Bytes, 0, pkcs8Bytes, pkcs8Header.length, pkcs1Length);
        return pkcs8Bytes;
    }

    /**
     * 解密数据（对应 Python decrypt_token_with_decoding）
     * 支持 HYBRID（RSA + AES/GCM）和纯 RSA
     */
    private String decryptWithPrivateKey(byte[] encryptedBytes, PrivateKey privateKey) throws Exception {
        boolean isHybrid = startsWithPrefix(encryptedBytes, PREFIX_HYBRID);

        if (isHybrid) {
            return decryptHybrid(encryptedBytes, privateKey);
        } else {
            return decryptPureRsa(encryptedBytes, privateKey);
        }
    }

    /**
     * HYBRID 模式解密（RSA 加密 AES 密钥，AES/EAX 加密数据）
     * Python 使用 AES.MODE_EAX，对应 Java BouncyCastle 的 EAXBlockCipher
     */
    private String decryptHybrid(byte[] encryptedBytes, PrivateKey privateKey) throws Exception {
        byte[] data = new byte[encryptedBytes.length - PREFIX_HYBRID.length];
        System.arraycopy(encryptedBytes, PREFIX_HYBRID.length, data, 0, data.length);

        int rsaKeySize = 256;
        byte[] encAesKey = new byte[rsaKeySize];
        byte[] nonce = new byte[16];
        byte[] tag = new byte[16];
        byte[] ciphertext = new byte[data.length - rsaKeySize - 32];

        System.arraycopy(data, 0, encAesKey, 0, rsaKeySize);
        System.arraycopy(data, rsaKeySize, nonce, 0, 16);
        System.arraycopy(data, rsaKeySize + 16, tag, 0, 16);
        System.arraycopy(data, rsaKeySize + 32, ciphertext, 0, ciphertext.length);

        Cipher rsaCipher = Cipher.getInstance("RSA/ECB/OAEPWithSHA-1AndMGF1Padding");
        rsaCipher.init(Cipher.DECRYPT_MODE, privateKey);
        byte[] aesKey = rsaCipher.doFinal(encAesKey);

        EAXBlockCipher eaxCipher = new EAXBlockCipher(new AESEngine());
        AEADParameters params = new AEADParameters(new KeyParameter(aesKey), 128, nonce);
        eaxCipher.init(false, params);
        
        byte[] ciphertextWithTag = new byte[ciphertext.length + tag.length];
        System.arraycopy(ciphertext, 0, ciphertextWithTag, 0, ciphertext.length);
        System.arraycopy(tag, 0, ciphertextWithTag, ciphertext.length, tag.length);
        
        byte[] decrypted = new byte[eaxCipher.getOutputSize(ciphertextWithTag.length)];
        int len = eaxCipher.processBytes(ciphertextWithTag, 0, ciphertextWithTag.length, decrypted, 0);
        try {
            len += eaxCipher.doFinal(decrypted, len);
        } catch (InvalidCipherTextException e) {
            throw new Exception("AES/EAX 解密失败: " + e.getMessage(), e);
        }
        
        return new String(decrypted, 0, len, StandardCharsets.UTF_8);
    }

    /**
     * 纯 RSA 解密
     */
    private String decryptPureRsa(byte[] encryptedBytes, PrivateKey privateKey) throws Exception {
        Cipher cipher = Cipher.getInstance("RSA/ECB/OAEPWithSHA-1AndMGF1Padding");
        cipher.init(Cipher.DECRYPT_MODE, privateKey);
        byte[] decrypted = cipher.doFinal(encryptedBytes);
        return new String(decrypted, StandardCharsets.UTF_8);
    }

    private boolean startsWithPrefix(byte[] data, byte[] prefix) {
        if (data.length < prefix.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if (data[i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }
}
