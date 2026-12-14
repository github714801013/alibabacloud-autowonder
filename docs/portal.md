# 门户网站维护

门户源码是 `website/index.html`，图片放在 `website/assets/`。这是独立的静态 HTML 页面，无需安装依赖或构建 AutoWonder 应用。

## 本地预览

在仓库根目录执行：

```sh
python3 -m http.server 8080 --bind 127.0.0.1 --directory website
```

访问 <http://127.0.0.1:8080/>。也可以直接在浏览器打开 `website/index.html`。

## 视频

视频卡片位于 `id="video-library"` 的区域，显示“点击观看”。点击卡片或首屏“观看演示”，会在站内弹窗中播放对应视频。

| 入口 | 播放地址 |
| --- | --- |
| 首屏“观看演示”及“产品介绍” | https://cloud.video.taobao.com/vod/fFRE0a0FdIN3AuaujCwPrxqRwYi9r5o5h8QA07CVG24.mp4 |
| 研发解读 | https://cloud.video.taobao.com/vod/Kw42GBfUJJV-4CmgSBZCfZAh8yLEMlXeft0K7B0zThU.mp4 |
| 客户对谈 | https://cloud.video.taobao.com/vod/_jj3vaiWRmleU8s8wq9-xkITpP8ci_LSgs7zQOcy-o0.mp4 |

更换视频时，更新对应 `<a class="media-card">` 的 `href`。产品介绍更换时，同步更新首屏 `id="video-open"` 的链接。标题和摘要直接在 HTML 中维护。

播放器使用浏览器原生视频控件，支持暂停、音量、进度和全屏；点击关闭、遮罩或按 Esc 会停止播放并释放视频资源，焦点返回原入口。视频在点击后才加载。弹窗提供“在新窗口打开”链接；保留入口的 `target="_blank" rel="noopener noreferrer"`，以支持修饰键打开和不支持弹窗的浏览器。

门户保存用户提供的原始 `cloud.video.taobao.com` 地址，不保存服务跳转后带临时鉴权参数的 CDN 地址，也不将视频文件提交到仓库。后续替换链接时应确认目标访客无需登录即可播放。

## 钉钉群二维码

替换 `website/assets/dingtalk-group.png` 即可更新。保留原始二维码和完整白边，不拉伸或裁剪。页面点击二维码可以查看原图。

## 首次发布

1. 仓库维护者在 **Settings → Pages → Build and deployment → Source** 选择 **GitHub Actions**。
2. 将门户 PR 合入 `main`。
3. 等待 **Publish AutoWonder portal** 工作流成功。如果 `github-pages` 环境要求审批，按仓库规则审批。
4. 访问 <https://aliyun.github.io/alibabacloud-autowonder/>。

后续修改 `website/` 并合入 `main` 后会自动发布。首次启用 Pages 晚于合并时，可手动运行工作流。工作流仅向上游仓库的 Pages 发布，不部署到 fork；无需个人访问令牌。

网站发布与 AutoWonder 应用部署相互独立。
