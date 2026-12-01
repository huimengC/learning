package com.hmdp.agent;

import com.hmdp.dto.Result;
import com.hmdp.utils.UserHolder;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;
import java.util.*;

/** Token exchange: RuoYi TokenService + original Redis login/UserHolder authentication. */
@RestController
@ConditionalOnProperty(name="hmdp.agent.enabled",havingValue="true")
@RequestMapping("/api/v1/agent")
public class AgentTokenController {
 private final AgentDelegationSecurity security;
 public AgentTokenController(AgentDelegationSecurity security){this.security=security;}
 @PostMapping("/token") public Result token(){
  Map<String,Object> result=new LinkedHashMap<>();result.put("accessToken",security.issue(UserHolder.getUser().getId()));result.put("expiresIn",300);return Result.ok(result);
 }
}
