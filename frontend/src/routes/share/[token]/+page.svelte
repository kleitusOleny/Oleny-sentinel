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

	// Upload states (when allowUpload is true)
	let isDragging = $state(false);
	let isUploading = $state(false);
	let uploadProgress = $state(0);
	let uploadStatus = $state<{ type: 'success' | 'error'; text: string } | null>(null);
	let fileInputRef: HTMLInputElement | undefined = $state();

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

	async function loadShareInfo() {
		if (!token) return;
		isLoading = true;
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

			// If single text file, preload preview
			if (!data.directory && isText(data.extension)) {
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
			errorState = {
				code: 500,
				message: err.message || 'Lỗi kết nối đến máy chủ.'
			};
		} finally {
			isLoading = false;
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

	function uploadFiles(files: File[]) {
		if (!files.length || isUploading) return;
		isUploading = true;
		uploadProgress = 0;
		uploadStatus = null;

		const formData = new FormData();
		for (const f of files) {
			formData.append('files', f);
		}

		const xhr = new XMLHttpRequest();
		xhr.open('POST', `${API_BASE}/share/${encodeURIComponent(token)}/upload`);

		xhr.upload.onprogress = (event) => {
			if (event.lengthComputable) {
				uploadProgress = Math.round((event.loaded / event.total) * 100);
			}
		};

		xhr.onload = async () => {
			isUploading = false;
			try {
				const data = JSON.parse(xhr.responseText);
				if (xhr.status >= 200 && xhr.status < 300 && data.status === 'success') {
					uploadProgress = 100;
					uploadStatus = {
						type: 'success',
						text: data.message || `Đã tải lên thành công ${files.length} tệp tin!`
					};
					await loadShareInfo();
				} else {
					uploadStatus = {
						type: 'error',
						text: data.message || 'Tải lên thất bại.'
					};
				}
			} catch {
				uploadStatus = {
					type: 'error',
					text: `Lỗi máy chủ (HTTP ${xhr.status}).`
				};
			}
		};

		xhr.onerror = () => {
			isUploading = false;
			uploadStatus = {
				type: 'error',
				text: 'Mất kết nối trong quá trình tải lên.'
			};
		};

		xhr.send(formData);
	}

	onMount(() => {
		loadShareInfo();
	});
</script>

<svelte:head>
	<title>{shareData ? `${shareData.title || shareData.name} — Server Sentinel Share` : 'Chia sẻ Tệp tin — Server Sentinel'}</title>
</svelte:head>

<div class="min-h-screen bg-[#070709] text-zinc-100 flex flex-col justify-between selection:bg-indigo-500/30">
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

							<a
								href={getDownloadUrl(undefined, false)}
								download={shareData.name}
								class="px-5 py-3 rounded-xl bg-gradient-to-r from-indigo-600 to-cyan-600 hover:from-indigo-500 hover:to-cyan-500 text-white text-xs sm:text-sm font-bold shadow-lg shadow-indigo-950/50 transition flex items-center justify-center gap-2 shrink-0"
							>
								<svg xmlns="http://www.w3.org/2000/svg" class="w-4 h-4" fill="none" viewBox="0 0 24 24" stroke="currentColor">
									<path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M3 16.5v2.25A2.25 2.25 0 0 0 5.25 21h13.5A2.25 2.25 0 0 0 21.75 18.75V16.5M16.5 12 12 16.5m0 0L7.5 12m4.5 4.5V3" />
								</svg>
								<span>Tải xuống tệp tin</span>
							</a>
						</div>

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
							onclick={loadShareInfo}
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
							onclick={() => !isUploading && fileInputRef?.click()}
							onkeydown={(e) => e.key === 'Enter' && !isUploading && fileInputRef?.click()}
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
								<svg xmlns="http://www.w3.org/2000/svg" class="w-6 h-6" fill="none" viewBox="0 0 24 24" stroke="currentColor">
									<path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M3 16.5v2.25A2.25 2.25 0 0 0 5.25 21h13.5A2.25 2.25 0 0 0 21.75 18.75V16.5m-13.5-9L12 3m0 0 4.5 4.5M12 3v13.5" />
								</svg>
							</div>

							<h2 class="text-sm font-bold text-zinc-100">
								{isUploading ? `Đang tải lên (${uploadProgress}%)...` : 'Kéo thả hoặc nhấn vào đây để tải tệp lên'}
							</h2>
							<p class="text-xs text-zinc-400 mt-1">
								Mọi người có đường dẫn này đều có thể gửi tệp tin trực tiếp vào thư mục <strong class="text-emerald-300">{shareData.name}</strong>.
							</p>

							{#if isUploading}
								<div class="max-w-md mx-auto mt-4">
									<div class="w-full h-2 rounded-full bg-zinc-800 overflow-hidden">
										<div
											class="h-full bg-gradient-to-r from-emerald-500 to-cyan-500 transition-all duration-200"
											style="width: {uploadProgress}%;"
										></div>
									</div>
								</div>
							{/if}

							{#if uploadStatus}
								<div class="mt-4 inline-flex items-center gap-2 px-3.5 py-2 rounded-xl text-xs font-medium {uploadStatus.type === 'success' ? 'bg-emerald-500/15 text-emerald-300 border border-emerald-500/30' : 'bg-rose-500/15 text-rose-300 border border-rose-500/30'}">
									{uploadStatus.text}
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
									<div class="p-4 flex flex-col sm:flex-row sm:items-center justify-between gap-3 hover:bg-zinc-800/30 transition">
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
											<a
												href={getDownloadUrl(item.relativeName, false)}
												download={item.name}
												class="px-3.5 py-1.5 rounded-xl bg-indigo-600 hover:bg-indigo-500 text-white text-xs font-semibold transition flex items-center gap-1.5"
											>
												<svg xmlns="http://www.w3.org/2000/svg" class="w-3.5 h-3.5" fill="none" viewBox="0 0 24 24" stroke="currentColor">
													<path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M3 16.5v2.25A2.25 2.25 0 0 0 5.25 21h13.5A2.25 2.25 0 0 0 21.75 18.75V16.5M16.5 12 12 16.5m0 0L7.5 12m4.5 4.5V3" />
												</svg>
												<span>Tải về</span>
											</a>
										</div>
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

<!-- PREVIEW MODAL FOR FOLDER ITEMS -->
{#if modalPreviewItem}
	<div class="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/80 backdrop-blur-sm">
		<div class="w-full max-w-4xl bg-zinc-900 border border-zinc-800 rounded-2xl overflow-hidden shadow-2xl flex flex-col max-h-[90vh]">
			<div class="px-5 py-3.5 border-b border-zinc-800 flex items-center justify-between gap-3">
				<h3 class="text-sm font-bold text-zinc-100 truncate">{modalPreviewItem.name}</h3>
				<div class="flex items-center gap-2 shrink-0">
					<a
						href={getDownloadUrl(modalPreviewItem.relativeName, false)}
						download={modalPreviewItem.name}
						class="px-3 py-1.5 rounded-lg bg-indigo-600 hover:bg-indigo-500 text-white text-xs font-semibold"
					>
						Tải xuống
					</a>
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
