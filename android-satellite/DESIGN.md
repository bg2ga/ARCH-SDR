# ARCH-SDR卫星 Design Brief

## Direction

Apple 风格深色移动界面。系统字体、低装饰、清晰的层级、统一圆角和稳定的安全区。

## Color roles

- Canvas: `#000000`
- Surface: `#1C1C1E`
- Surface elevated: `#2C2C2E`
- Ink: `#F5F5F7`
- Secondary: `#8E8E93`
- Accent: `#0A84FF`
- Success: `#30D158`
- Warning: `#FF9F0A`
- Danger: `#FF453A`

## Typography

- 页面标题：26–30sp，600
- 主数值：34–40sp，600
- 区块标题：20sp，600
- 正文：15–17sp，400
- 辅助值：13–14sp，400
- 所有交互目标至少 44dp

## Spacing / radius / elevation

- 页面边距：16dp
- 区块间距：14dp
- 卡片内边距：16–18dp
- 卡片圆角：20dp
- 胶囊圆角：999dp
- 使用底色和留白区分层级，不使用重阴影

## Layout and responsive rules

- 顶部标题必须避开状态栏和刘海。
- 内容可滚动，底部三段式导航固定。
- 接收、寻星、设置三页切换。
- 管线目录和 TLE 列表使用一行一项的 Apple 分组列表。
- 小屏不缩字号，改为滚动和换行。

## Component states

- 主按钮：蓝色可用，绿色接收中，红色停止。
- 禁用：低对比度。
- 选中分段：浅色底、深色文字。
- 列表行：按下时使用 elevated surface。

## Motion

只使用页面切换和状态变化的短淡入，不做持续装饰动画。

## Do / Don't

- Do：安全区、留白、精确对齐、统一色彩语义。
- Don't：功能注释、说明段落、重复标题、装饰渐变、密集彩色卡片。
