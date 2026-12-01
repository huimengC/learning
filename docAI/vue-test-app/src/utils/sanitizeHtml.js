// Dify web/app/components/base/svg-gallery/index.tsx: sanitize before DOM insertion.
import DOMPurify from 'dompurify'

export const sanitizeHtml = html => DOMPurify.sanitize(html)
