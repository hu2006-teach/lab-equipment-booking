package edu.lab.booking;

import java.util.Map;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/account")
public class AccountController {
    private final AccountService accounts;
    public AccountController(AccountService accounts){this.accounts=accounts;}
    @GetMapping public AccountService.Account current(Authentication auth){return accounts.current(auth);}
    @PutMapping public Map<String,String> update(@RequestBody AccountService.Change input,Authentication auth,HttpServletRequest request){
        var account=accounts.change(auth,input);
        var session=request.getSession(false);if(session!=null)session.invalidate();
        SecurityContextHolder.clearContext();
        return Map.of("username",account.username(),"message","账号设置已保存，请使用新账号和密码重新登录");
    }
}
