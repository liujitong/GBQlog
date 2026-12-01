package xyz.mlxkj.gbqlog.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import xyz.mlxkj.gbqlog.domain.entity.ApiToken;

public interface ApiTokenMapper extends BaseMapper<ApiToken> {

    @Select("SELECT user_id FROM api_token WHERE token_hash = #{hash} AND (expires_at IS NULL OR expires_at > CURRENT_TIMESTAMP)")
    Long findUserIdByTokenHash(@Param("hash") String hash);

    /**
     * 按哈希取整行，供 Wavelog 兼容 API 判定读写权限（看 {@code scopes}）并刷新 {@code last_used_at}。
     */
    @Select("SELECT * FROM api_token WHERE token_hash = #{hash} AND (expires_at IS NULL OR expires_at > CURRENT_TIMESTAMP)")
    ApiToken findByTokenHash(@Param("hash") String hash);
}
