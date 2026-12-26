# Google 和 Apple 登录

普通会员从 `/login` 发起登录。管理员继续使用 `/admin/login`。任一平台可单独启用，邮箱密码登录始终保留。

## 配置站点

在后端进程的环境变量中提供以下值。开发脚本也会加载本机的 `.local/application.properties`。在这个文件中可以用下表的 Spring 属性名写入相应的值。不要把密钥放进前端、聊天或版本库。

| 环境变量 | Spring 属性 | 用途 |
| --- | --- | --- |
| `SOCIAL_LOGIN_BASE_URL` | `app.social.base-url` | 用户打开的站点源，例如 `https://friends.example.com`。只包含协议、域名和可选端口 |
| `GOOGLE_CLIENT_ID` | `app.social.google-client-id` | Google Web 客户端 ID |
| `GOOGLE_CLIENT_SECRET` | `app.social.google-client-secret` | Google Web 客户端密钥 |
| `APPLE_CLIENT_ID` | `app.social.apple-client-id` | 与网站关联的 Apple Services ID |
| `APPLE_TEAM_ID` | `app.social.apple-team-id` | Apple Developer 团队 ID |
| `APPLE_KEY_ID` | `app.social.apple-key-id` | Sign in with Apple 私钥 ID |
| `APPLE_PRIVATE_KEY_PATH` | `app.social.apple-private-key-path` | 后端可读的 .p8 文件绝对路径。Windows 属性文件中建议使用正斜线 |
| `APPLE_CLIENT_SECRET` | `app.social.apple-client-secret` | 可选。已签发的客户端密钥 JWT，优先于上述团队、密钥 ID 和文件。使用时需要在到期前更新 |

项目使用同源回调，站点将 `/api/` 代理至 Spring Boot。不要重写回调的请求方法。开发环境和生产环境应分别配置应用和回调。Docker 部署使用私钥文件时，将文件只读挂载进后端容器，并填写容器内路径。

## 注册回调

1. 在 [Google Cloud](https://console.cloud.google.com/auth/clients) 创建 Web 应用 OAuth 客户端，设置授权受众和测试用户。把 `https://friends.example.com/api/auth/social/google/callback` 加入授权重定向 URI。本机可用 `http://localhost:5173` 作为站点源，对应回调为 `http://localhost:5173/api/auth/social/google/callback`。浏览器打开的域名和端口必须与配置一致。详见 [Google OpenID Connect 文档](https://developers.google.com/identity/openid-connect/openid-connect)。
2. 在 [Apple Developer](https://developer.apple.com/help/account/capabilities/configure-sign-in-with-apple-for-the-web/) 将 Services ID 关联到已启用 Sign in with Apple 的主 App ID，登记网站域名和返回地址 `https://friends.example.com/api/auth/social/apple/callback`。用自己的 HTTPS 域名替换示例域名。Apple 网页回调需要公网域名，不能使用 localhost 或 IP。允许 Apple 以表单 POST 回调。[创建 Apple 登录密钥](https://developer.apple.com/help/account/capabilities/create-a-sign-in-with-apple-private-key/)后只交给后端保管。
3. 修改配置后在项目目录运行 `.\dev.cmd api` 重启本地后端。检查 `/api/auth/social/providers` 的站点源和启用标志。启用标志仅表示已提供必要配置。请用测试账号实际授权一次以确认平台登记、域名和凭据均有效。

## 验收

- 从需要登录的页面进入，授权成功后应返回原页面。使用同一个浏览器标签页完成操作，保证 Redis 可用。
- 首次授权需要平台已验证的邮箱。新用户补全资料并通过 18 岁校验。已有同邮箱会员须输入原密码确认绑定，绑定完成后按平台账号标识登录。Apple 的隐藏邮箱也可使用。
- 取消授权或票据过期后可重新选择登录方式。授权码、平台令牌和会话令牌都不应出现在应用日志里。部署时对回调路径关闭查询参数日志。
- 线上请关闭演示接口和短信预览，限制 CORS 为自己的站点源。反向代理须保留 Apple 表单回调路径。
