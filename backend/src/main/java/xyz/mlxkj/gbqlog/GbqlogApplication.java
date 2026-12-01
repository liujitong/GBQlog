package xyz.mlxkj.gbqlog;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
@ConfigurationPropertiesScan
@MapperScan("xyz.mlxkj.gbqlog.mapper")
// DXCC 前缀库、LoTW 等定时任务依赖它
@EnableScheduling
public class GbqlogApplication {

    public static void main(String[] args) {
        SpringApplication.run(GbqlogApplication.class, args);
    }
}
