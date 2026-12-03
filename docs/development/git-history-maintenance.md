# Git 仓库体积与历史清理

仓库变大、一次提交出错、历史中包含不该保留的文件，是不同问题。先确定要改变的是本地存储、当前代码，还是整个提交历史，再选择处理方式；不要把“清理仓库”当作可以覆盖所有问题的一条命令。

本项目的[协作流程](git-workflow.md)禁止 force push，包括 `--force-with-lease`。本文解释历史改写的效果和限制，不为替换共享历史增加例外。

## 根据问题选择处理方式

| 需要解决的问题 | 处理方向 | 不会自动发生的结果 |
| --- | --- | --- |
| 本地对象存储需要整理 | 使用 Git 的常规维护与 `gc` 机制，按实际配置保留恢复宽限 | 不会删除分支仍引用的历史文件，也不改变提交身份 |
| 已共享的某次代码变更有误 | 按协作流程用 revert 形成反向提交，验证依赖与部署结果 | 不会抹掉原提交、恢复数据库或撤销已发生的外部副作用 |
| 文件需要从历史版本中移除 | 单独规划历史改写，明确路径、引用范围、使用方与恢复副本 | 不等同于普通删文件提交，也不会自动清除远端和其他克隆 |

普通 `git gc` 会整理对象存储；分支、标签、其他引用或 reflog 仍需要的对象不能仅因为文件已从当前目录删除就消失。压缩后的 pack 变小，也不能证明指定内容已从历史中移除。[Git 对象维护](https://git-scm.com/docs/git-gc)

撤销错误提交与删除历史内容也不同。revert 保留历史并增加反向修改；reset 则会按模式改变引用、索引或工作树，`--hard` 还可能丢失未提交内容，不能当作共享分支的通用回退办法。[Git revert](https://git-scm.com/docs/git-revert) · [Git reset](https://git-scm.com/docs/git-reset)

如果确实需要历史改写，应先与仓库负责人确定要保留的提交、分支和标签，以及使用方如何继续协作。即使当前文件内容最终相同，重写后的提交标识、合并关系和发布记录也可能变化，不能只比较最后一份文件树。

## 备份要能够独立恢复

开始任何改写前，先确认当前目录究竟是普通克隆、裸仓库，还是关联 worktree；再核对已提交内容、暂存改动、未暂存改动和未跟踪文件。只有提交哈希或 `git status` 输出不是备份，远端也不会替本地未提交内容保存副本。

恢复依据应是独立、可还原的副本：能够定位原引用和对象，包含需要保留的未提交文件，并且不依赖即将被改写或清理的对象库。关联 worktree 的 `.git` 通常是指向共享 Git 目录的文件，复制工作目录不会因此复制完整对象库，`du -sh .git` 也可能只测到这个指针文件。使用外部对象库等布局时同样需要核对依赖。验证副本能还原这些内容，才知道备份实际保护了什么。

末尾旧脚本的备份路径还有一个具体问题。假设在 `/work/project` 中运行：

```text
设置 BACKUP_DIR：../project-backup-时间戳
随后 cd ..：当前目录变为 /work
执行 cp 时目标：/project-backup-时间戳
```

变量中的相对路径不会在赋值时固定为绝对路径。进入父目录后，它又向上解析一级，因此实际备份不在预想的 `/work` 内。如果目标位置不可写，复制会失败；如果复制成功，打印出的相对路径也容易让人到错误位置寻找。不要根据“cp 执行完了”就认定副本位置和恢复内容正确。

## 理解过滤路径与保护检查

`git-filter-repo` 能按条件重写历史，但路径选项要与目标含义一致：

- `--path node_modules` 匹配仓库根下该路径及其后代，不代表所有嵌套目录中同名的 `node_modules`。
- `--path "*.zip"`、`--path "*.log"` 按字面路径处理，`--path` 不把星号当作通配符。工具另有 `--path-glob`，但选择它之前仍需明确实际匹配范围。
- 路径过滤不会自动追随文件历史上的改名；同一内容曾经使用不同路径时，需要把真实历史路径纳入范围。

这些区别决定删除了什么，而不仅是命令能否执行。末尾脚本连续运行三次过滤，不等于一次完整、准确的删除计划。[git-filter-repo 路径选项](https://github.com/newren/git-filter-repo/blob/main/Documentation/git-filter-repo.txt)

`git filter-repo --force` 的作用是绕过新克隆保护检查，不是让路径匹配更彻底。它与 `git push --force` 是两个命令上的选项，前者不会直接更新远端，也不使后者符合团队规则。

旧脚本为每次过滤追加 `|| true`。过滤失败后，这个组合仍返回成功，所以脚本开头的 `set -e` 不会在这些失败处停止，后续清理仍可能继续。最终打印“清理完成”不能证明三次过滤都成功。

## 恢复线索可能在过滤阶段就被清理

默认完整运行的 `git-filter-repo` 不只改写文件历史，还会处理引用、移除 `origin`、重置非裸仓库的索引与工作树，并过期 reflog、执行对象清理。不能把“过滤结束”视为一个保证仍可用 reflog 撤销的阶段，也不能认为直到旧脚本最后的 `gc` 才开始失去恢复线索。

`--partial` 或隐含部分模式的 `--refs` 会改变部分自动清理行为，但不能被概括为“保留全部恢复能力”；非裸仓库的工作树重置仍需核对，旧脚本末尾的显式清理也不会因为加入这些参数就消失。不要临时加一个选项，把旧脚本当作已经修好的执行方案。[过滤工具的工作方式](https://github.com/newren/git-filter-repo/blob/main/Documentation/git-filter-repo.txt)

脚本末尾还有三类动作：

| 动作 | 实际影响 |
| --- | --- |
| 删除 `.git/refs/original/` | 这个目录不是 git-filter-repo 承诺的恢复副本；删除物理目录也不能代表所有旧引用都已清除，引用还可能保存在 packed refs 或共享 Git 目录中 |
| `reflog expire --expire=now --all` | 立即过期引用更新记录，默认也处理关联 worktree 的 reflog，缩小通过这些记录找回旧状态的机会 |
| `gc --prune=now --aggressive` | 进行更耗费资源的对象整理，并取消不可达对象的通常保留宽限；仍会保留可达对象，且与并发写入交错时有对象丢失风险 |

reflog 不是独立备份，默认过期时间也可由配置改变。记录过期与对象删除是不同动作，但组合执行后，旧哈希可能已经没有可用对象与之对应；不能承诺只凭哈希就一定找得回来。[reflog](https://git-scm.com/docs/git-reflog) · [gc 的保留与并发限制](https://git-scm.com/docs/git-gc)

## 判断结果时同时看内容和引用

需要检查改写结果时，对照独立副本中的预期内容和引用：要删除的路径是否真的不再出现，需要保留的分支、标签、提交关系与文件内容是否仍然正确，未提交工作是否完整。目录大小或一条成功提示不能代替这些核对。恢复应从已经核实的独立副本出发，不能把即将清理的本仓 reflog 当作唯一退路。

旧脚本没有向远端推送的命令，最后的“可推送或替换远程”提示不表示远端已更新。完整过滤还可能已移除本地的 `origin` 配置，后续不能假定这个远端名称仍可用。

本地历史改写和 `gc` 不会清理服务器、其他克隆、平台缓存或已发布构件。若问题涉及泄露的凭据，还要撤销或轮换凭据，并处理实际副本范围；让某个仓库变小不是敏感信息已擦除的证明。共享历史如何处置必须符合现有协作规则，不能用强推替代结果核对和协作安排。

## 附录：保留的旧清理示例

旧资料首先给出 macOS 上通过 Homebrew 安装工具的方式：

```text
brew install git-filter-repo
```

这只是工具安装信息，不会分析或修复目标仓库；使用时还需核对工具版本与相应说明。下面完整保留原 `git-cleanup.sh` 内容用于辨认和解释既有脚本，包含前文指出的路径、吞错与恢复问题，**不是推荐执行方案**。代码块按文本展示，不要直接复制到工作仓库运行。

<details>
<summary>旧 git-cleanup.sh：完整历史示例</summary>

```text
#!/bin/bash

set -e

echo "🚀 分析当前仓库大小..."
du -sh .git

echo "🧹 执行 Git 清理操作"

# 确保 git-filter-repo 安装
if ! command -v git-filter-repo &> /dev/null; then
  echo "❌ 请先安装 git-filter-repo：https://github.com/newren/git-filter-repo"
  exit 1
fi

# 获取当前目录名作为仓库名
REPO_DIR=$(basename "$PWD")
BACKUP_DIR="../${REPO_DIR}-backup-$(date +%s)"

# 创建备份
echo "🗂 创建仓库备份到 $BACKUP_DIR"
cd ..
cp -r "$REPO_DIR" "$BACKUP_DIR"
cd "$REPO_DIR"

# 可配置你要删除的路径（多次执行）
git filter-repo --path node_modules --invert-paths --force || true
git filter-repo --path "*.zip" --invert-paths --force || true
git filter-repo --path "*.log" --invert-paths --force || true

# 清理无效对象
rm -rf .git/refs/original/
git reflog expire --expire=now --all
git gc --prune=now --aggressive

echo "✅ 清理完成，当前仓库大小为："
du -sh .git

echo "🎉 清理完成，历史精简。若确认无误，可推送或替换远程仓库"
```

</details>

[返回 Git 协作流程](git-workflow.md) · [返回 Wiki](../README.md)
