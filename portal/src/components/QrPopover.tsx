import { useEffect, useRef, useState } from 'react'
import { Check, Copy, QrCode } from 'lucide-react'
import { AnimatePresence, motion } from 'motion/react'
import { QRCodeSVG } from 'qrcode.react'

interface QrPopoverButtonProps {
  url: string
  version: string
  onCopyUrl?: () => void
}

export function QrPopoverButton({ url, version, onCopyUrl }: QrPopoverButtonProps) {
  const [open, setOpen] = useState(false)
  const [copied, setCopied] = useState(false)
  const containerRef = useRef<HTMLDivElement>(null)

  useEffect(() => {
    if (!open) return
    const handleOutside = (e: MouseEvent) => {
      if (containerRef.current && !containerRef.current.contains(e.target as Node)) {
        setOpen(false)
      }
    }
    const handleKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') setOpen(false)
    }
    document.addEventListener('mousedown', handleOutside)
    window.addEventListener('keydown', handleKey)
    return () => {
      document.removeEventListener('mousedown', handleOutside)
      window.removeEventListener('keydown', handleKey)
    }
  }, [open])

  const handleCopy = () => {
    if (navigator.clipboard?.writeText) {
      navigator.clipboard.writeText(url).catch(() => {})
    }
    setCopied(true)
    onCopyUrl?.()
    window.setTimeout(() => setCopied(false), 1800)
  }

  return (
    <div ref={containerRef} className="relative inline-block">
      <button
        type="button"
        onClick={() => setOpen((v) => !v)}
        aria-expanded={open}
        aria-haspopup="dialog"
        className="inline-flex items-center gap-2 px-5 py-3 rounded-full text-sm font-medium border cursor-pointer transition-all hover:opacity-90 active:scale-[0.98]"
        style={{
          backgroundColor: 'var(--surface-sub)',
          borderColor: 'var(--border)',
          color: 'var(--fg)',
        }}
      >
        <QrCode className="w-4 h-4" />
        <span>扫码下载</span>
      </button>

      <AnimatePresence>
        {open && (
          <motion.div
            role="dialog"
            aria-label="手机扫码下载 APK"
            initial={{ opacity: 0, y: 6, scale: 0.96 }}
            animate={{ opacity: 1, y: 0, scale: 1 }}
            exit={{ opacity: 0, y: 4, scale: 0.97 }}
            transition={{ duration: 0.2, ease: [0.22, 1, 0.36, 1] }}
            className="absolute right-0 sm:left-0 sm:right-auto top-full mt-2.5 w-52 max-w-[calc(100vw-2.5rem)] p-3.5 rounded-2xl border shadow-float z-50"
            style={{
              backgroundColor: 'var(--surface-elevated)',
              borderColor: 'var(--border)',
            }}
          >
            <div className="bg-white p-2.5 rounded-xl border border-zinc-100 flex items-center justify-center">
              <QRCodeSVG value={url} size={148} level="M" bgColor="#ffffff" fgColor="#111113" />
            </div>
            <div className="mt-3 text-center space-y-1">
              <p className="text-xs font-medium" style={{ color: 'var(--fg)' }}>
                手机扫码直接下载 Android 版
              </p>
              <p className="text-[11px] font-mono" style={{ color: 'var(--fg-muted)' }}>
                v{version} · 国内高速镜像
              </p>
            </div>
            <button
              type="button"
              onClick={handleCopy}
              className="mt-3 w-full inline-flex items-center justify-center gap-1.5 px-3 py-1.5 rounded-lg border text-xs cursor-pointer transition hover:opacity-85"
              style={{
                backgroundColor: 'var(--surface-sub)',
                borderColor: 'var(--border)',
                color: 'var(--fg)',
              }}
            >
              {copied ? <Check className="w-3.5 h-3.5" style={{ color: 'var(--teal)' }} /> : <Copy className="w-3.5 h-3.5" />}
              <span>{copied ? '已复制下载链接' : '复制 APK 直链'}</span>
            </button>
          </motion.div>
        )}
      </AnimatePresence>
    </div>
  )
}
