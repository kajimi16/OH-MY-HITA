import { useEffect, useState } from 'react'
import { AnimatePresence, motion } from 'motion/react'
import { BrandMark } from './BrandMark'

const SPLASH_SEEN_FLAG = 'ohmyhita_splash_seen_v1'

export function SplashScreen() {
  const [visible, setVisible] = useState<boolean>(() => {
    try {
      if (typeof window === 'undefined') return false
      if (window.matchMedia?.('(prefers-reduced-motion: reduce)').matches) return false
      return sessionStorage.getItem(SPLASH_SEEN_FLAG) !== '1'
    } catch {
      return false
    }
  })

  useEffect(() => {
    if (!visible) return
    const timer = window.setTimeout(() => {
      setVisible(false)
      try {
        sessionStorage.setItem(SPLASH_SEEN_FLAG, '1')
      } catch {
        // ignore storage errors
      }
    }, 560)
    return () => window.clearTimeout(timer)
  }, [visible])

  return (
    <AnimatePresence>
      {visible && (
        <motion.div
          key="splash"
          initial={{ opacity: 1 }}
          exit={{ opacity: 0, filter: 'blur(6px)' }}
          transition={{ duration: 0.34, ease: [0.22, 1, 0.36, 1] }}
          className="fixed inset-0 z-[100] flex flex-col items-center justify-center gap-5 select-none"
          style={{ backgroundColor: 'var(--bg)' }}
          aria-hidden="true"
        >
          <motion.div
            initial={{ opacity: 0, scale: 0.92, filter: 'blur(4px)' }}
            animate={{ opacity: 1, scale: 1, filter: 'blur(0px)' }}
            transition={{ duration: 0.28, ease: [0.22, 1, 0.36, 1] }}
            className="flex items-center gap-3"
          >
            <BrandMark size={38} />
            <span className="text-xl font-bold tracking-tight" style={{ color: 'var(--fg)' }}>
              OH-MY-HITA
            </span>
          </motion.div>

          <div
            className="w-40 h-1 rounded-full overflow-hidden"
            style={{ backgroundColor: 'var(--surface-sub)' }}
          >
            <motion.div
              initial={{ scaleX: 0 }}
              animate={{ scaleX: 1 }}
              transition={{ duration: 0.48, ease: [0.22, 1, 0.36, 1] }}
              className="h-full origin-left rounded-full"
              style={{
                background: 'linear-gradient(90deg, var(--accent) 0%, var(--teal) 100%)',
              }}
            />
          </div>
        </motion.div>
      )}
    </AnimatePresence>
  )
}
