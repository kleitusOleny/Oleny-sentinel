<script lang="ts">
	import { onMount } from 'svelte';
	import { page } from '$app/stores';
	import nekoIcon from '$lib/assets/neko-icon.png';

	interface SharedItem {
		name: string;
		relativeName: string;
		size: number;
		directory: boolean;
		lastModified: number;
		extension: string;
		mimeType: string;
	}

	interface ShareData {
		token: string;
		title: string;
		name: string;
		directory: boolean;
		allowUpload: boolean;
		expiresAt: number | null;
		downloadCount: number;
		uploadCount: number;
		createdAt: number;
		size?: number;
		extension?: string;
		mimeType?: string;
		lastModified?: number;
		items?: SharedItem[];
	}

	interface ShareTransferTask {
		id: string;
		type: 'upload' | 'download';
		name: string;
		size: number;
		loaded: number;
		progress: number;
		speedText: string;
		etaText: string;
		status: 'queued' | 'transferring' | 'processing' | 'completed' | 'cancelled' | 'error';
		errorMessage?: string;
		abortFn?: () => void;
	}

	const API_BASE = '/api';

	let token = $derived($page.params.token || '');
	let isLoading = $state(true);
	let errorState = $state<{ code: number; message: string } | null>(null);
	let shareData = $state<ShareData | null>(null);
	let searchQuery = $state('');

	// Preview states (single file & folder items)
	let previewText = $state('');
	let isLoadingTextPreview = $state(false);
	let modalPreviewItem = $state<SharedItem | null>(null);
	let modalPreviewText = $state('');
	let isModalPreviewLoading = $state(false);

	// Upload / Download transfer tracking
	let isDragging = $state(false);
	let fileInputRef: HTMLInputElement | undefined = $state();
	let transferTasks = $state<ShareTransferTask[]>([]);
	let isTrayOpen = $state(true);
	let uploadSummaryToast = $state<{ type: 'success' | 'error'; text: string } | null>(null);

	let activeTasks = $derived(
		transferTasks.filter((t) => t.status === 'queued' || t.status === 'transferring' || t.status === 'processing')
	);
	let isUploadingAny = $derived(
		transferTasks.some((t) => t.type === 'upload' && (t.status === 'queued' || t.status === 'transferring' || t.status === 'processing'))
	);
	let overallProgress = $derived.by(() => {
		const valid = transferTasks.filter((t) => t.status !== 'cancelled');
		if (valid.length === 0) return 0;
		const totalBytes = valid.reduce((sum, t) => sum + (t.size || 1), 0);
		const loadedBytes = valid.reduce((sum, t) => sum + (t.loaded || 0), 0);
		return Math.min(100, Math.round((loadedBytes / totalBytes) * 100));
	});

	let filteredItems = $derived.by(() => {
		const items = shareData?.items || [];
		if (!searchQuery.trim()) return items;
		const q = searchQuery.toLowerCase();
		return items.filter((item) => item.name.toLowerCase().includes(q));
	});

	function formatBytes(bytes: number | undefined, decimals = 1): string {
		if (!bytes || bytes === 0) return '0 B';
		const k = 1024;
		const sizes = ['B', 'KB', 'MB', 'GB', 'TB'];
		const i = Math.floor(Math.log(bytes) / Math.log(k));
		return parseFloat((bytes / Math.pow(k, i)).toFixed(decimals)) + ' ' + sizes[i];
	}

	function formatSpeed(bytesPerSec: number): string {
		if (!bytesPerSec || bytesPerSec <= 0) return '0 KB/s';
		if (bytesPerSec >= 1024 * 1024) {
			return `${(bytesPerSec / (1024 * 1024)).toFixed(1)} MB/s`;
		}
		return `${Math.max(1, Math.round(bytesPerSec / 1024))} KB/s`;
	}

	function formatEta(remainingBytes: number, bytesPerSec: number): string {
		if (!bytesPerSec || bytesPerSec <= 0 || remainingBytes <= 0) return '';
		const sec = Math.ceil(remainingBytes / bytesPerSec);
		if (sec < 60) return `còn ~${sec}s`;
		const min = Math.floor(sec / 60);
		const remSec = sec % 60;
		return `còn ~${min}p${remSec}s`;
	}

	function formatDate(timestamp: number | null | undefined): string {
		if (!timestamp) return 'Không giới hạn';
		return new Date(timestamp).toLocaleString('vi-VN', {
			year: 'numeric',
			month: '2-digit',
			day: '2-digit',
			hour: '2-digit',
			minute: '2-digit'
		});
	}

	function isImage(ext?: string) {
		return ['png', 'jpg', 'jpeg', 'gif', 'webp', 'svg', 'ico', 'bmp', 'avif'].includes((ext || '').toLowerCase());
	}

	function isVideo(ext?: string) {
		return ['mp4', 'webm', 'ogg', 'mov', 'mkv'].includes((ext || '').toLowerCase());
	}

	function isAudio(ext?: string) {
		return ['mp3', 'wav', 'ogg', 'm4a'].includes((ext || '').toLowerCase());
	}

	function isPdf(ext?: string) {
		return (ext || '').toLowerCase() === 'pdf';
	}

	function isText(ext?: string) {
		return ['txt', 'log', 'json', 'yml', 'yaml', 'xml', 'md', 'env', 'properties', 'js', 'ts', 'html', 'css', 'sh', 'sql', 'csv'].includes((ext || '').toLowerCase());
	}

	function isPreviewable(ext?: string) {
		return isImage(ext) || isVideo(ext) || isAudio(ext) || isPdf(ext) || isText(ext);
	}

	function getDownloadUrl(fileName?: string, inline = false): string {
		const params = new URLSearchParams();
		if (fileName) params.set('file', fileName);
		if (inline) params.set('inline', 'true');
		const qs = params.toString();
		return `${API_BASE}/share/${encodeURIComponent(token)}/download${qs ? `?${qs}` : ''}`;
	}

	async function loadShareInfo(silent = false) {
		if (!token) return;
		if (!silent) isLoading = true;
		errorState = null;
		try {
			const res = await fetch(`${API_BASE}/share/${encodeURIComponent(token)}`);
			const data = await res.json();
			if (!res.ok || data.status === 'error') {
				errorState = {
					code: res.status,
					message: data.message || 'Không thể truy cập đường dẫn chia sẻ này.'
				};
				shareData = null;
				return;
			}
			shareData = data;

			if (!silent && !data.directory && isText(data.extension)) {
				isLoadingTextPreview = true;
				try {
					const pRes = await fetch(`${API_BASE}/share/${encodeURIComponent(token)}/preview`);
					const pData = await pRes.json();
					if (pRes.ok && pData.status === 'success') {
						previewText = pData.content || '';
					}
				} catch {
					// Ignore text preview error
				} finally {
					isLoadingTextPreview = false;
				}
			}
		} catch (err: any) {
			if (!silent) {
				errorState = {
					code: 500,
					message: err.message || 'Lỗi kết nối đến máy chủ.'
				};
			}
		} finally {
			if (!silent) isLoading = false;
		}
	}

	async function openItemPreview(item: SharedItem) {
		modalPreviewItem = item;
		modalPreviewText = '';
		if (isText(item.extension)) {
			isModalPreviewLoading = true;
			try {
				const res = await fetch(`${API_BASE}/share/${encodeURIComponent(token)}/preview?file=${encodeURIComponent(item.relativeName)}`);
				const data = await res.json();
				modalPreviewText = res.ok && data.status === 'success' ? (data.content || '') : (data.message || 'Không thể xem trước tệp này.');
			} catch (err: any) {
				modalPreviewText = `Lỗi: ${err.message}`;
			} finally {
				isModalPreviewLoading = false;
			}
		}
	}

	function handleFileSelection(e: Event) {
		const input = e.target as HTMLInputElement;
		if (input.files && input.files.length > 0) {
			uploadFiles(Array.from(input.files));
			input.value = '';
		}
	}

	function handleDrop(e: DragEvent) {
		e.preventDefault();
		isDragging = false;
		if (e.dataTransfer?.files && e.dataTransfer.files.length > 0) {
			uploadFiles(Array.from(e.dataTransfer.files));
		}
	}

	async function uploadFiles(files: File[]) {
		if (!files.length) return;
		isTrayOpen = true;
		uploadSummaryToast = null;

		const newTasks: { task: ShareTransferTask; file: File }[] = files.map((file) => ({
			file,
			task: {
				id: `up_${Date.now()}_${Math.random().toString(36).substring(2, 7)}`,
				type: 'upload',
				name: file.name,
				size: file.size || 1,
				loaded: 0,
				progress: 0,
				speedText: 'Đang chờ...',
				etaText: '',
				status: 'queued'
			}
		}));

		transferTasks = [...newTasks.map((x) => x.task), ...transferTasks];

		let successCount = 0;
		let failCount = 0;

		// Upload từng file tuần tự để hiển thị tiến độ rõ ràng, tránh nghẽn băng thông
		for (const item of newTasks) {
			const task = transferTasks.find((t) => t.id === item.task.id);
			if (!task || task.status === 'cancelled') continue;

			const ok = await uploadSingleFile(task, item.file);
			if (ok) successCount++;
			else if (task.status === 'error') failCount++;
		}

		if (successCount > 0) {
			await loadShareInfo(true);
			uploadSummaryToast = {
				type: 'success',
				text: failCount > 0
					? `Đã tải lên ${successCount} tệp thành công, ${failCount} tệp lỗi.`
					: `Đã tải lên thành công ${successCount} tệp tin!`
			};
		} else if (failCount > 0) {
			uploadSummaryToast = {
				type: 'error',
				text: `Tải lên thất bại ${failCount} tệp tin.`
			};
		}
	}

	function uploadSingleFile(task: ShareTransferTask, file: File): Promise<boolean> {
		return new Promise((resolve) => {
			task.status = 'transferring';
			task.speedText = 'Đang kết nối...';

			const formData = new FormData();
			formData.append('files', file);

			const xhr = new XMLHttpRequest();
			let lastTime = Date.now();
			let lastLoaded = 0;

			task.abortFn = () => {
				xhr.abort();
				task.status = 'cancelled';
				task.speedText = 'Đã hủy';
				task.etaText = '';
				resolve(false);
			};

			xhr.open('POST', `${API_BASE}/share/${encodeURIComponent(token)}/upload`);

			xhr.upload.onprogress = (event) => {
				if (event.lengthComputable) {
					const now = Date.now();
					const dt = (now - lastTime) / 1000;
					task.loaded = event.loaded;
					task.size = event.total || task.size;
					task.progress = Math.min(100, Math.round((event.loaded / event.total) * 100));

					if (dt >= 0.4) {
						const speed = (event.loaded - lastLoaded) / dt;
						task.speedText = formatSpeed(speed);
						task.etaText = formatEta(event.total - event.loaded, speed);
						lastTime = now;
						lastLoaded = event.loaded;
					}

					if (event.loaded >= event.total) {
						task.status = 'processing';
						task.speedText = 'Đang lưu trên máy chủ...';
						task.etaText = '';
					}
				}
			};

			xhr.onload = () => {
				if (task.status === 'cancelled') return resolve(false);
				try {
					const data = JSON.parse(xhr.responseText);
					if (xhr.status >= 200 && xhr.status < 300 && data.status === 'success') {
						task.status = 'completed';
						task.progress = 100;
						task.loaded = task.size;
						task.speedText = 'Hoàn tất';
						task.etaText = '';
						resolve(true);
					} else {
						task.status = 'error';
						task.errorMessage = data.message || `Lỗi HTTP ${xhr.status}`;
						task.speedText = 'Thất bại';
						task.etaText = '';
						resolve(false);
					}
				} catch {
					task.status = 'error';
					task.errorMessage = `Lỗi máy chủ (HTTP ${xhr.status})`;
					task.speedText = 'Thất bại';
					task.etaText = '';
					resolve(false);
				}
			};

			xhr.onerror = () => {
				if (task.status === 'cancelled') return resolve(false);
				task.status = 'error';
				task.errorMessage = 'Mất kết nối mạng trong lúc tải lên.';
				task.speedText = 'Lỗi mạng';
				task.etaText = '';
				resolve(false);
			};

			xhr.send(formData);
		});
	}

	async function startDownload(fileName?: string, knownSize = 0) {
		const displayName = fileName || shareData?.name || 'download';
		const existing = transferTasks.find(
			(t) => t.type === 'download' && t.name === displayName && (t.status === 'transferring' || t.status === 'queued')
		);
		if (existing) {
			isTrayOpen = true;
			return;
		}

		const controller = new AbortController();
		const task: ShareTransferTask = {
			id: `dl_${Date.now()}_${Math.random().toString(36).substring(2, 7)}`,
			type: 'download',
			name: displayName,
			size: knownSize || 0,
			loaded: 0,
			progress: 0,
			speedText: 'Đang kết nối...',
			etaText: '',
			status: 'transferring',
			abortFn: () => {
				controller.abort();
			}
		};

		transferTasks = [task, ...transferTasks];
		isTrayOpen = true;

		// Reactive reference inside $state array
		const reactiveTask = transferTasks.find((t) => t.id === task.id)!;

		try {
			const url = getDownloadUrl(fileName, false);
			const res = await fetch(url, { signal: controller.signal });
			if (!res.ok) {
				throw new Error(`Không thể tải tệp (HTTP ${res.status})`);
			}

			const headerLen = Number(res.headers.get('content-length') || 0);
			const totalBytes = headerLen > 0 ? headerLen : knownSize;
			if (totalBytes > 0) {
				reactiveTask.size = totalBytes;
			}

			if (!res.body) {
				throw new Error('Trình duyệt không hỗ trợ đọc luồng dữ liệu.');
			}

			const reader = res.body.getReader();
			const chunks: BlobPart[] = [];
			let receivedBytes = 0;
			let lastTime = Date.now();
			let lastLoaded = 0;

			while (true) {
				const { done, value } = await reader.read();
				if (done) break;
				if (value) {
					chunks.push(value);
					receivedBytes += value.length;
					reactiveTask.loaded = receivedBytes;

					if (reactiveTask.size > 0) {
						reactiveTask.progress = Math.min(100, Math.round((receivedBytes / reactiveTask.size) * 100));
					}

					const now = Date.now();
					const dt = (now - lastTime) / 1000;
					if (dt >= 0.35) {
						const speed = (receivedBytes - lastLoaded) / dt;
						reactiveTask.speedText = formatSpeed(speed);
						if (reactiveTask.size > 0) {
							reactiveTask.etaText = formatEta(reactiveTask.size - receivedBytes, speed);
						}
						lastTime = now;
						lastLoaded = receivedBytes;
					}
				}
			}

			reactiveTask.status = 'processing';
			reactiveTask.speedText = 'Đang lưu tệp...';
			reactiveTask.etaText = '';

			const blob = new Blob(chunks, { type: res.headers.get('content-type') || 'application/octet-stream' });
			const blobUrl = URL.createObjectURL(blob);
			const a = document.createElement('a');
			a.href = blobUrl;
			a.download = displayName;
			document.body.appendChild(a);
			a.click();
			document.body.removeChild(a);
			setTimeout(() => URL.revokeObjectURL(blobUrl), 5000);

			reactiveTask.size = receivedBytes || reactiveTask.size;
			reactiveTask.loaded = reactiveTask.size;
			reactiveTask.progress = 100;
			reactiveTask.status = 'completed';
			reactiveTask.speedText = 'Đã tải xong';

			// Cập nhật lại lượt tải
			loadShareInfo(true);
		} catch (err: any) {
			if (err.name === 'AbortError') {
				reactiveTask.status = 'cancelled';
				reactiveTask.speedText = 'Đã hủy';
				reactiveTask.etaText = '';
			} else {
				reactiveTask.status = 'error';
				reactiveTask.errorMessage = err.message || 'Lỗi khi tải xuống tệp tin.';
				reactiveTask.speedText = 'Thất bại';
				reactiveTask.etaText = '';
			}
		}
	}

	function cancelTransfer(task: ShareTransferTask) {
		task.abortFn?.();
		task.status = 'cancelled';
		task.speedText = 'Đã hủy';
		task.etaText = '';
	}

	function clearFinishedTransfers() {
		transferTasks = transferTasks.filter((t) => t.status === 'queued' || t.status === 'transferring' || t.status === 'processing');
	}

	onMount(() => {
		loadShareInfo();
	});
</script>

<svelte:head>
	<title>{shareData ? `${shareData.title || shareData.name} — Server Sentinel Share` : 'Chia sẻ Tệp tin — Server Sentinel'}</title>
</svelte:head>

<div class="min-h-screen bg-[#070709] text-zinc-100 flex flex-col justify-between selection:bg-indigo-500/30 pb-20">
	<!-- TOP BAR -->
	<header class="border-b border-zinc-800/80 bg-zinc-950/80 backdrop-blur-xl sticky top-0 z-30">
		<div class="max-w-5xl mx-auto px-4 py-3 flex items-center justify-between gap-3">
			<div class="flex items-center gap-3 min-w-0">
				<img src={nekoIcon} alt="Sentinel" class="w-8 h-8 object-contain shrink-0" />
				<div class="min-w-0">
					<span class="font-extrabold tracking-wider bg-gradient-to-r from-violet-400 via-indigo-400 to-cyan-400 bg-clip-text text-transparent text-sm sm:text-base">
						SENTINEL SHARE
					</span>
					<span class="block text-[10px] text-zinc-500 truncate">Chia sẻ & Lưu trữ tệp tin an toàn</span>
				</div>
			</div>

			{#if shareData}
				<div class="flex items-center gap-2">
					{#if activeTasks.length > 0}
						<button
							type="button"
							onclick={() => (isTrayOpen = !isTrayOpen)}
							class="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-full text-[11px] font-semibold bg-sky-500/15 text-sky-300 border border-sky-500/30 cursor-pointer"
						>
							<span class="w-2 h-2 rounded-full bg-sky-400 animate-ping"></span>
							<span>Đang truyền ({overallProgress}%)</span>
						</button>
					{/if}
					{#if shareData.allowUpload}
						<span class="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-full text-[11px] font-semibold bg-emerald-500/15 text-emerald-300 border border-emerald-500/30">
							<span class="w-1.5 h-1.5 rounded-full bg-emerald-400 animate-pulse"></span>
							Cho phép tải lên
						</span>
					{:else}
						<span class="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-full text-[11px] font-semibold bg-indigo-500/15 text-indigo-300 border border-indigo-500/30">
							Chỉ xem & tải xuống
						</span>
					{/if}
				</div>
			{/if}
		</div>
	</header>

	<!-- MAIN CONTENT -->
	<main class="flex-1 max-w-5xl w-full mx-auto px-4 py-6 sm:py-10">
		{#if isLoading}
			<div class="flex flex-col items-center justify-center py-24 gap-3 text-zinc-400">
				<div class="w-10 h-10 border-4 border-indigo-500/30 border-t-indigo-400 rounded-full animate-spin"></div>
				<p class="text-xs font-medium">Đang kiểm tra đường dẫn chia sẻ...</p>
			</div>
		{:else if errorState}
			<div class="max-w-md mx-auto mt-10 p-6 sm:p-8 rounded-2xl bg-zinc-900/60 border border-rose-500/30 text-center space-y-4 shadow-2xl">
				<div class="w-14 h-14 mx-auto rounded-2xl bg-rose-500/10 border border-rose-500/30 flex items-center justify-center text-rose-400">
					<svg xmlns="http://www.w3.org/2000/svg" class="w-7 h-7" fill="none" viewBox="0 0 24 24" stroke="currentColor">
						<path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M12 9v2m0 4h.01m-6.938 4h13.856c1.54 0 2.502-1.667 1.732-3L13.732 4c-.77-1.333-2.694-1.333-3.464 0L3.34 16c-.77 1.333.192 3 1.732 3z" />
					</svg>
				</div>
				<div>
					<h1 class="text-lg font-bold text-zinc-100">
						{errorState.code === 410 ? 'Đường dẫn đã hết hạn' : 'Không thể truy cập'}
					</h1>
					<p class="text-xs text-zinc-400 mt-1">{errorState.message}</p>
				</div>
				<a
					href="/"
					class="inline-block px-4 py-2 rounded-xl text-xs font-semibold bg-zinc-800 hover:bg-zinc-700 text-zinc-200 transition"
				>
					Về trang chủ Sentinel
				</a>
			</div>
		{:else if shareData}
			{#if !shareData.directory}
				<!-- SINGLE FILE SHARE VIEW -->
				{@const singleDlTask = transferTasks.find((t) => t.type === 'download' && t.name === shareData?.name && (t.status === 'transferring' || t.status === 'processing'))}
				<div class="max-w-3xl mx-auto space-y-6">
					<div class="p-6 rounded-2xl bg-zinc-900/60 border border-zinc-800/80 backdrop-blur-xl shadow-2xl space-y-5">
						<div class="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
							<div class="flex items-start gap-4 min-w-0">
								<div class="w-12 h-12 rounded-2xl bg-indigo-500/15 border border-indigo-500/30 flex items-center justify-center text-indigo-400 shrink-0">
									<svg xmlns="http://www.w3.org/2000/svg" class="w-6 h-6" fill="none" viewBox="0 0 24 24" stroke="currentColor">
										<path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M19.5 14.25v-2.625a3.375 3.375 0 0 0-3.375-3.375h-1.5A1.125 1.125 0 0 1 13.5 7.125v-1.5a3.375 3.375 0 0 0-3.375-3.375H8.25m2.25 0H5.625c-.621 0-1.125.504-1.125 1.125v17.25c0 .621.504 1.125 1.125 1.125h12.75c.621 0 1.125-.504 1.125-1.125V11.25a9 9 0 0 0-9-9Z" />
									</svg>
								</div>
								<div class="min-w-0">
									<h1 class="text-base sm:text-lg font-bold text-zinc-100 break-words">
										{shareData.title || shareData.name}
									</h1>
									{#if shareData.title && shareData.title !== shareData.name}
										<p class="text-xs text-zinc-400 font-mono truncate mt-0.5">{shareData.name}</p>
									{/if}
									<div class="flex flex-wrap items-center gap-3 text-[11px] text-zinc-400 mt-2">
										<span>Dung lượng: <strong class="text-zinc-200">{formatBytes(shareData.size)}</strong></span>
										<span>•</span>
										<span>Lượt tải: <strong class="text-zinc-200">{shareData.downloadCount}</strong></span>
										<span>•</span>
										<span>Hết hạn: <strong class="text-zinc-200">{formatDate(shareData.expiresAt)}</strong></span>
									</div>
								</div>
							</div>

							<div class="flex flex-col items-stretch sm:items-end gap-1.5 shrink-0">
								<button
									type="button"
									onclick={() => startDownload(undefined, shareData?.size || 0)}
									disabled={!!singleDlTask}
									class="px-5 py-3 rounded-xl bg-gradient-to-r from-indigo-600 to-cyan-600 hover:from-indigo-500 hover:to-cyan-500 text-white text-xs sm:text-sm font-bold shadow-lg shadow-indigo-950/50 transition flex items-center justify-center gap-2 cursor-pointer disabled:opacity-60"
								>
									{#if singleDlTask}
										<svg class="animate-spin w-4 h-4" xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24">
											<circle class="opacity-25" cx="12" cy="12" r="10" stroke="currentColor" stroke-width="4"></circle>
											<path class="opacity-75" fill="currentColor" d="M4 12a8 8 0 018-8V0C5.373 0 0 5.373 0 12h4zm2 5.291A7.962 7.962 0 014 12H0c0 3.042 1.135 5.824 3 7.938l3-2.647z"></path>
										</svg>
										<span>Đang tải ({singleDlTask.progress}%)...</span>
									{:else}
										<svg xmlns="http://www.w3.org/2000/svg" class="w-4 h-4" fill="none" viewBox="0 0 24 24" stroke="currentColor">
											<path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M3 16.5v2.25A2.25 2.25 0 0 0 5.25 21h13.5A2.25 2.25 0 0 0 21.75 18.75V16.5M16.5 12 12 16.5m0 0L7.5 12m4.5 4.5V3" />
										</svg>
										<span>Tải xuống tệp tin</span>
									{/if}
								</button>
								<a
									href={getDownloadUrl(undefined, false)}
									download={shareData.name}
									class="text-[11px] text-zinc-500 hover:text-zinc-300 text-center sm:text-right underline"
								>
									Tải trực tiếp bằng trình duyệt
								</a>
							</div>
						</div>

						<!-- INLINE DOWNLOAD PROGRESS FOR SINGLE FILE -->
						{#if singleDlTask}
							<div class="p-4 rounded-xl bg-zinc-950/80 border border-indigo-500/30 space-y-2">
								<div class="flex items-center justify-between text-xs">
									<span class="font-semibold text-indigo-300">Đang tải xuống: {singleDlTask.name}</span>
									<div class="flex items-center gap-3">
										<span class="text-zinc-400 font-mono">{singleDlTask.speedText} {singleDlTask.etaText}</span>
										<button
											type="button"
											onclick={() => cancelTransfer(singleDlTask)}
											class="text-rose-400 hover:text-rose-300 font-semibold cursor-pointer"
										>
											Hủy
										</button>
									</div>
								</div>
								<div class="w-full h-2.5 rounded-full bg-zinc-800 overflow-hidden">
									<div
										class="h-full bg-gradient-to-r from-indigo-500 to-cyan-400 transition-all duration-200"
										style="width: {singleDlTask.progress}%;"
									></div>
								</div>
								<div class="flex items-center justify-between text-[11px] text-zinc-400 font-mono">
									<span>{formatBytes(singleDlTask.loaded)} / {singleDlTask.size > 0 ? formatBytes(singleDlTask.size) : '...'}</span>
									<span class="font-bold text-cyan-300">{singleDlTask.progress}%</span>
								</div>
							</div>
						{/if}

						<!-- INLINE PREVIEW -->
						{#if isImage(shareData.extension)}
							<div class="rounded-xl bg-zinc-950 border border-zinc-800 p-3 flex items-center justify-center overflow-hidden">
								<img src={getDownloadUrl(undefined, true)} alt={shareData.name} class="max-h-[65vh] w-auto rounded-lg object-contain" />
							</div>
						{:else if isVideo(shareData.extension)}
							<div class="rounded-xl bg-black border border-zinc-800 overflow-hidden">
								<!-- svelte-ignore a11y_media_has_caption -->
								<video src={getDownloadUrl(undefined, true)} controls class="w-full max-h-[65vh]"></video>
							</div>
						{:else if isAudio(shareData.extension)}
							<div class="p-4 rounded-xl bg-zinc-950 border border-zinc-800">
								<audio src={getDownloadUrl(undefined, true)} controls class="w-full"></audio>
							</div>
						{:else if isPdf(shareData.extension)}
							<div class="rounded-xl bg-zinc-950 border border-zinc-800 overflow-hidden h-[65vh]">
								<iframe src={getDownloadUrl(undefined, true)} title={shareData.name} class="w-full h-full"></iframe>
							</div>
						{:else if isText(shareData.extension)}
							<div class="rounded-xl bg-zinc-950 border border-zinc-800 p-4 max-h-[55vh] overflow-auto">
								{#if isLoadingTextPreview}
									<p class="text-xs text-zinc-500">Đang tải nội dung xem trước...</p>
								{:else}
									<pre class="text-xs text-zinc-300 font-mono whitespace-pre-wrap break-words">{previewText}</pre>
								{/if}
							</div>
						{/if}
					</div>
				</div>
			{:else}
				<!-- SHARED FOLDER / PUBLIC UPLOAD FOLDER VIEW -->
				<div class="space-y-6">
					<!-- Folder Header -->
					<div class="p-5 sm:p-6 rounded-2xl bg-zinc-900/60 border border-zinc-800/80 backdrop-blur-xl flex flex-col sm:flex-row sm:items-center justify-between gap-4">
						<div class="flex items-start gap-4">
							<div class="w-12 h-12 rounded-2xl {shareData.allowUpload ? 'bg-emerald-500/15 border-emerald-500/30 text-emerald-400' : 'bg-amber-500/15 border-amber-500/30 text-amber-400'} border flex items-center justify-center shrink-0">
								<svg xmlns="http://www.w3.org/2000/svg" class="w-6 h-6" fill="none" viewBox="0 0 24 24" stroke="currentColor">
									<path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M2.25 12.75V12A2.25 2.25 0 0 1 4.5 9.75h15A2.25 2.25 0 0 1 21.75 12v.75m-8.69-6.44-2.12-2.12a1.5 1.5 0 0 0-1.061-.44H4.5A2.25 2.25 0 0 0 2.25 6v12a2.25 2.25 0 0 0 2.25 2.25h15A2.25 2.25 0 0 0 21.75 18V9a2.25 2.25 0 0 0-2.25-2.25h-5.379a1.5 1.5 0 0 1-1.06-.44Z" />
								</svg>
							</div>
							<div>
								<h1 class="text-lg font-bold text-zinc-100">{shareData.title || shareData.name}</h1>
								<div class="flex flex-wrap items-center gap-3 text-[11px] text-zinc-400 mt-1">
									<span>Thư mục: <strong class="text-zinc-200">{shareData.name}</strong></span>
									<span>•</span>
									<span>Số tệp: <strong class="text-zinc-200">{shareData.items?.length || 0}</strong></span>
									{#if shareData.expiresAt}
										<span>•</span>
										<span>Hết hạn: <strong class="text-zinc-200">{formatDate(shareData.expiresAt)}</strong></span>
									{/if}
								</div>
							</div>
						</div>

						<button
							type="button"
							onclick={() => loadShareInfo(false)}
							class="px-3.5 py-2 rounded-xl bg-zinc-800 hover:bg-zinc-700 text-xs font-semibold text-zinc-200 transition self-start sm:self-center cursor-pointer"
						>
							Làm mới danh sách
						</button>
					</div>

					<!-- UPLOAD DROPZONE (if allowUpload) -->
					{#if shareData.allowUpload}
						<div
							role="button"
							tabindex="0"
							ondragover={(e) => { e.preventDefault(); isDragging = true; }}
							ondragleave={() => (isDragging = false)}
							ondrop={handleDrop}
							onclick={() => fileInputRef?.click()}
							onkeydown={(e) => e.key === 'Enter' && fileInputRef?.click()}
							class="p-6 sm:p-8 rounded-2xl border-2 border-dashed transition-all text-center cursor-pointer {isDragging ? 'border-emerald-400 bg-emerald-500/10' : 'border-zinc-700/80 bg-zinc-900/40 hover:border-emerald-500/50 hover:bg-zinc-900/70'}"
						>
							<input
								type="file"
								multiple
								bind:this={fileInputRef}
								onchange={handleFileSelection}
								class="hidden"
							/>

							<div class="w-12 h-12 mx-auto rounded-2xl bg-emerald-500/15 border border-emerald-500/30 flex items-center justify-center text-emerald-400 mb-3">
								{#if isUploadingAny}
									<svg class="animate-spin w-6 h-6" xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24">
										<circle class="opacity-25" cx="12" cy="12" r="10" stroke="currentColor" stroke-width="4"></circle>
										<path class="opacity-75" fill="currentColor" d="M4 12a8 8 0 018-8V0C5.373 0 0 5.373 0 12h4zm2 5.291A7.962 7.962 0 014 12H0c0 3.042 1.135 5.824 3 7.938l3-2.647z"></path>
									</svg>
								{:else}
									<svg xmlns="http://www.w3.org/2000/svg" class="w-6 h-6" fill="none" viewBox="0 0 24 24" stroke="currentColor">
										<path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M3 16.5v2.25A2.25 2.25 0 0 0 5.25 21h13.5A2.25 2.25 0 0 0 21.75 18.75V16.5m-13.5-9L12 3m0 0 4.5 4.5M12 3v13.5" />
									</svg>
								{/if}
							</div>

							<h2 class="text-sm font-bold text-zinc-100">
								{isUploadingAny ? `Đang tải lên (${overallProgress}%) — Nhấn để thêm tệp khác` : 'Kéo thả hoặc nhấn vào đây để tải tệp lên'}
							</h2>
							<p class="text-xs text-zinc-400 mt-1">
								Mọi người có đường dẫn này đều có thể gửi tệp tin trực tiếp vào thư mục <strong class="text-emerald-300">{shareData.name}</strong>.
							</p>

							{#if uploadSummaryToast}
								<div class="mt-4 inline-flex items-center gap-2 px-3.5 py-2 rounded-xl text-xs font-medium {uploadSummaryToast.type === 'success' ? 'bg-emerald-500/15 text-emerald-300 border border-emerald-500/30' : 'bg-rose-500/15 text-rose-300 border border-rose-500/30'}">
									{uploadSummaryToast.text}
								</div>
							{/if}
						</div>
					{/if}

					<!-- FOLDER FILE LIST -->
					<div class="rounded-2xl bg-zinc-900/50 border border-zinc-800/80 overflow-hidden">
						<div class="p-4 border-b border-zinc-800/80 flex flex-col sm:flex-row sm:items-center justify-between gap-3">
							<h3 class="text-sm font-bold text-zinc-100">Tệp tin trong thư mục ({filteredItems.length})</h3>
							<input
								type="text"
								bind:value={searchQuery}
								placeholder="Tìm tên tệp tin..."
								class="w-full sm:w-64 bg-zinc-950 border border-zinc-800 rounded-xl px-3.5 py-1.5 text-xs text-zinc-200 outline-none focus:border-indigo-500"
							/>
						</div>

						{#if filteredItems.length === 0}
							<div class="py-14 text-center text-xs text-zinc-500">
								Chưa có tệp tin nào trong thư mục này.
							</div>
						{:else}
							<div class="divide-y divide-zinc-800/50">
								{#each filteredItems as item (item.relativeName)}
									{@const activeDl = transferTasks.find((t) => t.type === 'download' && t.name === item.name && (t.status === 'transferring' || t.status === 'processing'))}
									<div class="p-4 flex flex-col gap-2.5 hover:bg-zinc-800/30 transition">
										<div class="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
											<div class="flex items-center gap-3 min-w-0">
												<div class="w-9 h-9 rounded-xl bg-zinc-800 border border-zinc-700/60 flex items-center justify-center text-indigo-400 shrink-0 text-[10px] font-bold uppercase">
													{item.extension ? item.extension.slice(0, 4) : 'FILE'}
												</div>
												<div class="min-w-0">
													<p class="text-xs sm:text-sm font-medium text-zinc-100 truncate">{item.name}</p>
													<p class="text-[11px] text-zinc-500">
														{formatBytes(item.size)} • {formatDate(item.lastModified)}
													</p>
												</div>
											</div>

											<div class="flex items-center gap-2 shrink-0 self-end sm:self-center">
												{#if isPreviewable(item.extension)}
													<button
														type="button"
														onclick={() => openItemPreview(item)}
														class="px-3 py-1.5 rounded-xl bg-zinc-800 hover:bg-zinc-700 text-zinc-200 text-xs font-medium transition cursor-pointer"
													>
														Xem trước
													</button>
												{/if}
												<button
													type="button"
													onclick={() => startDownload(item.relativeName, item.size)}
													disabled={!!activeDl}
													class="px-3.5 py-1.5 rounded-xl bg-indigo-600 hover:bg-indigo-500 text-white text-xs font-semibold transition flex items-center gap-1.5 cursor-pointer disabled:opacity-60"
												>
													{#if activeDl}
														<svg class="animate-spin w-3.5 h-3.5" xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24">
															<circle class="opacity-25" cx="12" cy="12" r="10" stroke="currentColor" stroke-width="4"></circle>
															<path class="opacity-75" fill="currentColor" d="M4 12a8 8 0 018-8V0C5.373 0 0 5.373 0 12h4zm2 5.291A7.962 7.962 0 014 12H0c0 3.042 1.135 5.824 3 7.938l3-2.647z"></path>
														</svg>
														<span>{activeDl.progress}%</span>
													{:else}
														<svg xmlns="http://www.w3.org/2000/svg" class="w-3.5 h-3.5" fill="none" viewBox="0 0 24 24" stroke="currentColor">
															<path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M3 16.5v2.25A2.25 2.25 0 0 0 5.25 21h13.5A2.25 2.25 0 0 0 21.75 18.75V16.5M16.5 12 12 16.5m0 0L7.5 12m4.5 4.5V3" />
														</svg>
														<span>Tải về</span>
													{/if}
												</button>
											</div>
										</div>

										{#if activeDl}
											<div class="pl-12 pr-1 space-y-1">
												<div class="w-full h-1.5 rounded-full bg-zinc-800 overflow-hidden">
													<div
														class="h-full bg-gradient-to-r from-indigo-500 to-cyan-400 transition-all duration-200"
														style="width: {activeDl.progress}%;"
													></div>
												</div>
												<div class="flex items-center justify-between text-[10px] text-zinc-400 font-mono">
													<span>{formatBytes(activeDl.loaded)} / {formatBytes(activeDl.size)} • {activeDl.speedText} {activeDl.etaText}</span>
													<button type="button" onclick={() => cancelTransfer(activeDl)} class="text-rose-400 hover:underline cursor-pointer">Hủy</button>
												</div>
											</div>
										{/if}
									</div>
								{/each}
							</div>
						{/if}
					</div>
				</div>
			{/if}
		{/if}
	</main>

	<footer class="text-center py-6 border-t border-zinc-900/80 text-[11px] text-zinc-600">
		Server Sentinel • Hệ thống chia sẻ và nhận tệp tin trực tuyến
	</footer>
</div>

<!-- FLOATING TRANSFER PROGRESS PANEL (UPLOAD & DOWNLOAD) -->
{#if transferTasks.length > 0}
	<div class="fixed bottom-4 right-4 left-4 sm:left-auto sm:w-96 z-40">
		{#if isTrayOpen}
			<div class="bg-zinc-900/95 backdrop-blur-xl border border-zinc-700/80 rounded-2xl shadow-2xl overflow-hidden">
				<div class="px-4 py-3 bg-zinc-950/80 border-b border-zinc-800 flex items-center justify-between gap-2">
					<div class="flex items-center gap-2 min-w-0">
						{#if activeTasks.length > 0}
							<span class="w-2.5 h-2.5 rounded-full bg-emerald-400 animate-pulse shrink-0"></span>
							<span class="text-xs font-bold text-zinc-100 truncate">
								Đang truyền {activeTasks.length} tệp ({overallProgress}%)
							</span>
						{:else}
							<span class="w-2.5 h-2.5 rounded-full bg-indigo-400 shrink-0"></span>
							<span class="text-xs font-bold text-zinc-100">Tiến trình truyền tải ({transferTasks.length})</span>
						{/if}
					</div>
					<div class="flex items-center gap-2 shrink-0">
						{#if activeTasks.length === 0}
							<button
								type="button"
								onclick={clearFinishedTransfers}
								class="text-[11px] text-zinc-400 hover:text-zinc-200 cursor-pointer"
							>
								Xóa danh sách
							</button>
						{/if}
						<button
							type="button"
							onclick={() => (isTrayOpen = false)}
							class="px-2 py-0.5 rounded-lg bg-zinc-800 hover:bg-zinc-700 text-[11px] text-zinc-300 cursor-pointer"
						>
							Thu gọn
						</button>
					</div>
				</div>

				<div class="max-h-64 overflow-y-auto divide-y divide-zinc-800/60">
					{#each transferTasks as task (task.id)}
						<div class="p-3 space-y-1.5 text-xs">
							<div class="flex items-center justify-between gap-2">
								<div class="flex items-center gap-2 min-w-0">
									<span class="px-1.5 py-0.5 rounded text-[10px] font-bold uppercase shrink-0 {task.type === 'upload' ? 'bg-emerald-500/15 text-emerald-300' : 'bg-indigo-500/15 text-indigo-300'}">
										{task.type === 'upload' ? 'Lên' : 'Xuống'}
									</span>
									<span class="font-medium text-zinc-200 truncate" title={task.name}>{task.name}</span>
								</div>
								{#if task.status === 'transferring' || task.status === 'queued'}
									<button
										type="button"
										onclick={() => cancelTransfer(task)}
										class="text-[11px] text-rose-400 hover:text-rose-300 font-semibold shrink-0 cursor-pointer"
									>
										Hủy
									</button>
								{:else}
									<span class="text-[11px] font-bold shrink-0 {task.status === 'completed' ? 'text-emerald-400' : task.status === 'error' ? 'text-rose-400' : task.status === 'cancelled' ? 'text-zinc-500' : 'text-amber-300'}">
										{task.status === 'completed' ? '100%' : task.speedText}
									</span>
								{/if}
							</div>

							<div class="w-full h-1.5 rounded-full bg-zinc-800 overflow-hidden">
								<div
									class="h-full transition-all duration-200 {task.status === 'error' ? 'bg-rose-500' : task.status === 'completed' ? 'bg-emerald-500' : task.type === 'upload' ? 'bg-gradient-to-r from-emerald-500 to-teal-400' : 'bg-gradient-to-r from-indigo-500 to-cyan-400'}"
									style="width: {task.progress}%;"
								></div>
							</div>

							<div class="flex items-center justify-between text-[10px] text-zinc-400 font-mono">
								<span>
									{formatBytes(task.loaded)} / {task.size > 0 ? formatBytes(task.size) : '...'}
								</span>
								<span class="truncate max-w-[180px] text-right">
									{#if task.status === 'error'}
										<span class="text-rose-400">{task.errorMessage || 'Lỗi'}</span>
									{:else}
										{task.speedText} {task.etaText} ({task.progress}%)
									{/if}
								</span>
							</div>
						</div>
					{/each}
				</div>
			</div>
		{:else}
			<button
				type="button"
				onclick={() => (isTrayOpen = true)}
				class="ml-auto flex items-center gap-2.5 px-4 py-2.5 rounded-full bg-zinc-900/95 border border-zinc-700 shadow-2xl text-xs font-semibold text-zinc-100 hover:bg-zinc-800 cursor-pointer"
			>
				{#if activeTasks.length > 0}
					<span class="w-2.5 h-2.5 rounded-full bg-emerald-400 animate-pulse"></span>
					<span>Đang truyền {activeTasks.length} tệp ({overallProgress}%)</span>
				{:else}
					<span class="w-2.5 h-2.5 rounded-full bg-indigo-400"></span>
					<span>Tiến trình ({transferTasks.length})</span>
				{/if}
			</button>
		{/if}
	</div>
{/if}

<!-- PREVIEW MODAL FOR FOLDER ITEMS -->
{#if modalPreviewItem}
	<div class="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/80 backdrop-blur-sm">
		<div class="w-full max-w-4xl bg-zinc-900 border border-zinc-800 rounded-2xl overflow-hidden shadow-2xl flex flex-col max-h-[90vh]">
			<div class="px-5 py-3.5 border-b border-zinc-800 flex items-center justify-between gap-3">
				<h3 class="text-sm font-bold text-zinc-100 truncate">{modalPreviewItem.name}</h3>
				<div class="flex items-center gap-2 shrink-0">
					<button
						type="button"
						onclick={() => modalPreviewItem && startDownload(modalPreviewItem.relativeName, modalPreviewItem.size)}
						class="px-3 py-1.5 rounded-lg bg-indigo-600 hover:bg-indigo-500 text-white text-xs font-semibold cursor-pointer"
					>
						Tải xuống
					</button>
					<button
						type="button"
						onclick={() => (modalPreviewItem = null)}
						class="px-3 py-1.5 rounded-lg bg-zinc-800 hover:bg-zinc-700 text-zinc-200 text-xs cursor-pointer"
					>
						Đóng
					</button>
				</div>
			</div>

			<div class="p-4 overflow-auto flex-1 bg-zinc-950 flex items-center justify-center">
				{#if isImage(modalPreviewItem.extension)}
					<img src={getDownloadUrl(modalPreviewItem.relativeName, true)} alt={modalPreviewItem.name} class="max-h-[72vh] w-auto object-contain rounded-lg" />
				{:else if isVideo(modalPreviewItem.extension)}
					<!-- svelte-ignore a11y_media_has_caption -->
					<video src={getDownloadUrl(modalPreviewItem.relativeName, true)} controls class="w-full max-h-[72vh]"></video>
				{:else if isAudio(modalPreviewItem.extension)}
					<audio src={getDownloadUrl(modalPreviewItem.relativeName, true)} controls class="w-full max-w-lg"></audio>
				{:else if isPdf(modalPreviewItem.extension)}
					<iframe src={getDownloadUrl(modalPreviewItem.relativeName, true)} title={modalPreviewItem.name} class="w-full h-[72vh] rounded-lg"></iframe>
				{:else if isText(modalPreviewItem.extension)}
					{#if isModalPreviewLoading}
						<p class="text-xs text-zinc-500">Đang tải nội dung...</p>
					{:else}
						<pre class="w-full text-xs text-zinc-300 font-mono whitespace-pre-wrap break-words">{modalPreviewText}</pre>
					{/if}
				{/if}
			</div>
		</div>
	</div>
{/if}
