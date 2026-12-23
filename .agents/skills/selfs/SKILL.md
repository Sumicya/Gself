---
name: selfs
description: >
  Sumicya 规范模式。用于用户说“按规范”“selfs”“GLOBAL.md”“读证”或要求按
  Sumicya/selfs 约束执行的任务。先取生效提交 SHA，读全文，给一行读证，再动代码。
argument-hint: "[任务描述]"
license: GPL-3.0
---

# Selfs

用户说“按规范”时，指 `Sumicya/selfs` 的 `GLOBAL.md`。不要把规范当背景知识，按下列顺序执行。

## 执行顺序

1. 取生效提交，不猜 `main`：
   ```sh
   git ls-remote https://github.com/Sumicya/selfs.git refs/heads/main
   ```
   或：
   ```sh
   gh api repos/Sumicya/selfs/commits/main --jq .sha
   ```
2. 读该提交的 `GLOBAL.md` 全文，不要只读摘要：
   ```sh
   curl -fsSL "https://raw.githubusercontent.com/Sumicya/selfs/<sha>/GLOBAL.md"
   ```
3. 在回复开头给一行读证：
   ```text
   Sumicya/selfs/GLOBAL.md @ <sha>，<字节数> B。
   ```
   没有这一行，视为没读。
4. 再读当前项目 `README.md`、相关实现、测试与 workflow。先定义问题边界和判据，再改代码。
5. 交付必须给可执行命令、真实读数、复算命令、回退版本；产物给 run 链接、artifact 链接与任意目录可跑的下载命令。
6. 未验证就标“未验证”，不把推断写成事实；不写“不能代表/不能证明/不能一概而论/需要注意的是”。
7. 收尾固定写：需要用户做什么、当前卡点、下一轮第一件事。

## 约束

- 规范正文是唯一权威；本 skill 只负责取文与执行顺序。
- 规范更新后重新取 SHA，不沿用旧读证。
- 用户明确要求“检讨”时，按规范的数量、七项要素、字数标记和复验命令在聊天中交付，不写进仓库。
