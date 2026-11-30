# 实验设备预约与管理系统

Java 17 + Spring Boot 3.5 + Vue 3 + MySQL 8.4 的课程项目。

支持学生、教师、管理员；设备分类和资产台账、二维码标签、时段预约、教师初审与管理员终审、冲突检查、签到归还、报修维修、超时提醒、违约记录、统计及CSV导出。各角色均可验证当前密码后修改本人账号和密码，旧会话随凭据变更撤销。

## Windows 本地启动

使用 PowerShell 7，在项目根目录执行：

```powershell
./scripts/setup-tools.ps1 -IncludeMySql
. ./scripts/use-tools.ps1
Push-Location frontend
npm.cmd ci
Pop-Location
./scripts/start-demo.ps1 -Build
```

浏览器访问 http://127.0.0.1:5173 。后端8080，MySQL3307；默认仅本机访问。每台电脑自行初始化数据库与凭据，不复制他人的密码文件。首次初始化的演示账号信息仅保存在本机 `.local/development-secrets.json`；用户修改后的密码不会写回初始化文件。教师和管理员权限由已有管理员授权，公开注册只生成学生角色。

## 验证

```powershell
. ./scripts/use-tools.ps1
mvn.cmd -f backend/pom.xml "-Dmaven.repo.local=$PWD/.tools/m2" test
Push-Location frontend
npm.cmd run build
Pop-Location
```

2026年11月29日后端57项H2/MockMvc测试及前端构建通过；浏览器校验脚本位于scripts，需要先启动本地数据库与服务，并准备独立测试数据。此项目用于本地课程演示，生产部署、完整性能压测及备份恢复验证另行实施。

## 数据口径

使用率按实际签到至归还的使用时长，除以当前登记设备数与已观察小时的乘积，按24小时自然日计，不扣维修停用。教师和管理员查看全平台聚合，学生查看个人使用占平台容量的比例。二维码使用当前站点地址，本机地址不能直接供手机访问。

## 仓库范围

仓库只保存项目代码、依赖锁文件、测试和运行说明。课程实验报告、会议纪要、提交模板及压缩包留在本地，不上传；本地数据库、凭据、浏览器配置及构建产物同样排除。
