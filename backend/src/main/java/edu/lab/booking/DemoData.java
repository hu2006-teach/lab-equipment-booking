package edu.lab.booking;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Component
@Profile("local & !prod")
public class DemoData implements ApplicationRunner {
    private final JdbcTemplate jdbc;
    private final PasswordEncoder encoder;
    private final String password;

    public DemoData(JdbcTemplate jdbc, PasswordEncoder encoder,
                    @Value("${lab.demo-password:}") String password) {
        this.jdbc = jdbc;
        this.encoder = encoder;
        this.password = password;
    }

    @Override
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void run(ApplicationArguments args) {
        jdbc.queryForObject("SELECT setting_value FROM app_setting WHERE setting_key='account.names.lock' FOR UPDATE",String.class);
        boolean initialized=jdbc.queryForObject("SELECT COUNT(*) FROM app_setting WHERE setting_key='demo.accounts.initialized'",Long.class)>0;
        if(!initialized) {
            // An upgraded database may already use custom privileged names. Never add a known
            // default-password administrator merely because the old literal name is absent.
            if(roleCount("ADMIN")==0) {
                if(!nameAvailable("admin"))throw new IllegalStateException("No administrator exists and the bootstrap account name is unavailable; configure an administrator without replacing an existing account");
                createUser("admin","ADMIN");
            }
            if(nameAvailable("student"))createUser("student","USER");
            if(roleCount("TEACHER")==0&&nameAvailable("teacher")) {
                createUser("teacher","USER");
                Long teacherId=jdbc.queryForObject("SELECT id FROM app_user WHERE username='teacher'",Long.class);
                jdbc.update("INSERT INTO user_profile(user_id,role) VALUES (?,'TEACHER')",teacherId);
            }
            jdbc.query("SELECT id,username FROM app_user",(rs,row)->new Object[]{rs.getLong("id"),rs.getString("username")})
                .forEach(account->{
                    String name=(String)account[1];Long id=(Long)account[0];
                    var owners=jdbc.query("SELECT user_id FROM account_alias WHERE username=?",(rs,n)->rs.getLong(1),name);
                    if(owners.isEmpty())jdbc.update("INSERT INTO account_alias(username,user_id) VALUES (?,?)",name,id);
                    else if(!owners.get(0).equals(id))throw new IllegalStateException("Account alias ownership is inconsistent");
                });
            jdbc.update("INSERT INTO app_setting(setting_key,setting_value) VALUES ('demo.accounts.initialized','true')");
        }
        if (jdbc.queryForObject("SELECT COUNT(*) FROM equipment", Long.class) == 0L) {
            jdbc.update("INSERT INTO equipment(code,name,category,location,status) VALUES (?,?,?,?,?)",
                "LAB-001", "数字示波器", "电子测量", "实验楼 A201", "AVAILABLE");
            jdbc.update("INSERT INTO equipment(code,name,category,location,status) VALUES (?,?,?,?,?)",
                "LAB-002", "电子显微镜", "光学观察", "实验楼 B302", "MAINTENANCE");
            jdbc.update("INSERT INTO equipment(code,name,category,location,status) VALUES (?,?,?,?,?)",
                "LAB-003", "高精度电子天平", "分析测量", "实验楼 A105", "AVAILABLE");
        }
    }

    private void createUser(String username, String role) {
        if (password == null || password.length()<12)
            throw new IllegalArgumentException("Initial local demonstration accounts require LAB_DEMO_PASSWORD with at least 12 characters");
        if (jdbc.queryForObject("SELECT COUNT(*) FROM app_user WHERE username = ?", Long.class, username) == 0L) {
            jdbc.update("INSERT INTO app_user(username,password_hash,role,enabled) VALUES (?,?,?,?)",
                username, encoder.encode(password), role, true);
        }
    }
    private boolean nameAvailable(String name) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM app_user WHERE username=?",Long.class,name)==0
            &&jdbc.queryForObject("SELECT COUNT(*) FROM account_alias WHERE username=?",Long.class,name)==0;
    }
    private long roleCount(String role) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM app_user u LEFT JOIN user_profile p ON p.user_id=u.id WHERE COALESCE(p.role,CASE WHEN u.role='ADMIN' THEN 'ADMIN' ELSE 'STUDENT' END)=?",Long.class,role);
    }
}
