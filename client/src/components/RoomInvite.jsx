import { QRCodeSVG } from 'qrcode.react'
import { toast } from 'sonner'
import Button from './Button'

export default function RoomInvite({ code }) {
  const link = new URL('/', window.location.origin)
  link.searchParams.set('join', code)
  async function copy() {
    try {
      await navigator.clipboard.writeText(link.href)
      toast.success('Invite link copied')
    } catch {
      toast.error('Select the invite link to copy it.')
    }
  }
  return <details className="mt-3 border-t border-rule">
    <summary className="cursor-pointer font-bold pt-3 min-h-11">Share QR code and link</summary>
    <div className="text-center">
      <QRCodeSVG value={link.href} marginSize={4} size={224} level="M" role="img"
        aria-label="Scan to join this room" className="mx-auto max-w-full h-auto" />
      <p className="text-sm mb-3">Scan and enter your name to join.</p>
      <input aria-label="Invite link" readOnly value={link.href} onFocus={e => e.target.select()}
        className="w-full text-sm p-2 border border-rule rounded-md" />
      <Button className="mt-3" variant="ghost" onClick={copy}>Copy invite link</Button>
    </div>
  </details>
}
