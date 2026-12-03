import { useState } from 'react'
import { ArrowDown, Download } from 'lucide-react'
import { motion } from 'motion/react'
import type { CommunitySnapshot, PluginsSnapshot } from '../../types'
import { DesktopDownloadCard } from '../DesktopDownloadCard'
import { QrPopoverButton } from '../QrPopover'
import { CampusStripSection } from './CampusStripSection'
import { CommunityAndDownloadSection } from './CommunityAndDownloadSection'
import { CrossPlatformSection } from './CrossPlatformSection'
import { HeroTimetablePreview } from './HeroTimetablePreview'
import { PluginArchitectureSection } from './PluginArchitectureSection'
import { PresetPlaygroundSection } from './PresetPlaygroundSection'

interface HomeViewProps {
  community: CommunitySnapshot | null
  plugins: PluginsSnapshot | null
  onGoPlugins: () => void
  onGoTasks: (track?: 'ecosystem') => void
  onCopyText: (text: string, msg: string) => void
}

export function HomeView({
  community,
  plugins,
  onGoPlugins,
  onGoTasks,
  onCopyText,
}: HomeViewProps) {
  const [heroSettled, setHeroSettled] = useState(false)
  const [phoneSettled, setPhoneSettled] = useState(false)

  const release = community?.latestRelease ?? {
    version: '0.11.0',
    tag: 'v0.11.0',
    url: 'https://github.com/kajimi16/OH-MY-HITA/releases/latest',
    mirrorUrl: 'https://ani2-ext.kajimi.cc/hita/releases/oh-my-hita-latest.apk',
  }

  return (
    <div>
      {/* 1. 极简首屏：无顶标签、无框线、大字号留白 + 大尺寸真实课表手机壳 */}
      <section id="overview" className="relative pt-10 pb-12 sm:pt-16 sm:pb-16">
        <div className="max-w-6xl mx-auto px-5 sm:px-8 grid grid-cols-1 lg:grid-cols-12 gap-14 lg:gap-10 items-center min-h-[calc(100vh-8.5rem)]">
          <motion.div
            initial={{ opacity: 0, y: 10, filter: 'blur(4px)' }}
            animate={{ opacity: 1, y: 0, filter: heroSettled ? 'none' : 'blur(0px)' }}
            onAnimationComplete={() => setHeroSettled(true)}
            transition={{ duration: 0.55, ease: [0.22, 1, 0.36, 1] }}
            className="relative z-30 lg:col-span-6 space-y-6"
          >
            <h1 className="display-title text-5xl sm:text-6xl lg:text-[64px] font-bold">
              OH-MY-HITA
            </h1>

            <p className="text-xl sm:text-2xl font-medium tracking-tight" style={{ color: 'var(--fg)' }}>
              万物皆插件的微内核课表。
            </p>

            <p className="text-[15px] sm:text-base leading-relaxed max-w-md" style={{ color: 'var(--fg-muted)' }}>
              哈工大一校三区开源共创。32 个官方插件与 6 套整合包按需装卸，Android 与桌面端同步推进。
            </p>

            <div className="grid grid-cols-1 sm:grid-cols-2 items-start gap-3 pt-3">
              <div className="flex flex-wrap items-center gap-2">
                <a
                  href={release.mirrorUrl}
                  target="_blank"
                  rel="noreferrer"
                  className="inline-flex items-center gap-2 px-6 py-3 rounded-full text-sm font-medium text-white transition hover:opacity-90 active:scale-[0.98]"
                  style={{ backgroundColor: 'var(--accent)' }}
                >
                  <Download className="w-4 h-4" />
                  <span>下载 Android 版</span>
                </a>

                <QrPopoverButton
                  url={release.mirrorUrl}
                  version={release.version}
                  onCopyUrl={() => onCopyText(release.mirrorUrl, '已复制国内高速镜像 APK 链接')}
                />
              </div>
              <DesktopDownloadCard data={community} />
            </div>
          </motion.div>

          <motion.div
            initial={{ opacity: 0, y: 14, filter: 'blur(5px)' }}
            animate={{ opacity: 1, y: 0, filter: phoneSettled ? 'none' : 'blur(0px)' }}
            onAnimationComplete={() => setPhoneSettled(true)}
            transition={{ duration: 0.65, delay: 0.08, ease: [0.22, 1, 0.36, 1] }}
            className="relative z-10 lg:col-span-6"
          >
            <HeroTimetablePreview />
          </motion.div>
        </div>

        <div className="mt-10 flex justify-center">
          <a
            href="#presets"
            className="inline-flex items-center gap-1.5 text-xs tracking-wide transition-opacity opacity-55 hover:opacity-90"
            style={{ color: 'var(--fg)' }}
          >
            <span>往下看看</span>
            <ArrowDown className="w-3.5 h-3.5" />
          </a>
        </div>
      </section>

      {/* 2. 官方整合包：居中大留白舞台 + 悬浮双卫星卡片 */}
      <PresetPlaygroundSection pluginsData={plugins} onGoPlugins={onGoPlugins} />

      {/* 3. 微内核架构：Keynote 悬浮分层玻璃结构 */}
      <PluginArchitectureSection pluginsData={plugins} onGoPlugins={onGoPlugins} />

      {/* 4. 一校三区：紧凑呼吸条 + 复刻参考站半透明毛玻璃推送通知条 */}
      <CampusStripSection onGoCampusTasks={() => onGoTasks('ecosystem')} />

      {/* 5. Compose Desktop：居中桌面 + 右下前景手机叠层 */}
      <CrossPlatformSection />

      {/* 6. 开源共创 & 下载中心：无缝纯白开放式排版 */}
      <CommunityAndDownloadSection
        community={community}
        plugins={plugins}
        onGoTasks={() => onGoTasks()}
        onGoPlugins={onGoPlugins}
        onCopyText={onCopyText}
      />
    </div>
  )
}
