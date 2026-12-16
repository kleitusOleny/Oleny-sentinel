import type { Handle } from '@sveltejs/kit';
import { env } from '$env/dynamic/private';

const BACKEND_URL = env.BACKEND_URL || 'http://localhost:8081/api';

export const handle: Handle = async ({ event, resolve }) => {
	const { url, request } = event;

	// Ghi nhận lượt truy cập trang (chỉ GET trang HTML, bỏ qua /api, /_app, /favicon, asset tĩnh)
	if (
		request.method === 'GET' &&
		!url.pathname.startsWith('/api/') &&
		!url.pathname.startsWith('/_app/') &&
		!url.pathname.startsWith('/favicon') &&
		!url.pathname.includes('.')
	) {
		const accept = request.headers.get('accept') || '';
		if (accept.includes('text/html')) {
			const cfIp = request.headers.get('cf-connecting-ip');
			const xff = request.headers.get('x-forwarded-for');
			let clientIp = cfIp || (xff ? xff.split(',')[0].trim() : '');
			if (!clientIp) {
				try {
					clientIp = event.getClientAddress();
				} catch {
					clientIp = '';
				}
			}

			fetch(`${BACKEND_URL}/metrics/visit`, {
				method: 'POST',
				headers: { 'Content-Type': 'application/json' },
				body: JSON.stringify({
					path: url.pathname,
					clientIp
				})
			}).catch(() => {});
		}
	}

	return resolve(event);
};
