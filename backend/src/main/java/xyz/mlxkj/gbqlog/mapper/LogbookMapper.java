package xyz.mlxkj.gbqlog.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import xyz.mlxkj.gbqlog.domain.entity.Logbook;

import java.util.List;
import java.util.Map;

public interface LogbookMapper extends BaseMapper<Logbook> {

    @Select("""
            SELECT l.id, l.name, l.station_id, l.visibility, o.role
            FROM logbook l
            JOIN logbook_operator o ON o.logbook_id = l.id
            WHERE o.user_id = #{userId}
            ORDER BY l.id
            """)
    List<Map<String, Object>> findMine(@Param("userId") Long userId);
}
