<script lang="ts">
	import { onMount } from 'svelte';
	import QRCode from 'qrcode';
	import { transferQueue } from '$lib/stores/transferQueue.svelte';
	import MobileFileUploadModal from './MobileFileUploadModal.svelte';

	interface SharedLink {
		token: string;
		targetPath: string;
		directory: boolean;
		allowUpload: boolean;
		title: string;
		expiresAt: number | null;
		downloadCount: number;
		uploadCount: number;
		createdAt: number;
	}

	interface FileItem {
		name: string;
		path: string;
		size: number;
		directory: boolean;
		lastModified: number;
		extension: string;
		mimeType: string;
	}

	interface Props {
		apiBase: string;
		initialSearchQuery?: string;
		initialPath?: string;
		showToolbar?: boolean;
		overrideItems?: FileItem[] | null;
		onpreview: (item: FileItem) => void;
		ondownload: (item: FileItem) => void;
	}

	let { 
		apiBase, 
		initialSearchQuery = '', 
		initialPath = '', 
		showToolbar = true,
		overrideItems = null,
		onpreview, 
		ondownload 
	}: Props = $props();

	// State
	let currentPath = $state(initialPath);
	let items = $state<FileItem[]>([]);
	let isLoading = $state(false);
	let errorMessage = $state('');
	let viewMode = $state<'table' | 'grid'>('table');
	let searchQuery = $state(initialSearchQuery);
	let fileInputRef: HTMLInputElement;

	// New Folder Dialog
	let showNewFolderModal = $state(false);
	let newFolderName = $state('');
	let isCreatingFolder = $state(false);

	// Mobile Upload Modal Dialog
	let showMobileUploadModal = $state(false);

	// Delete confirmation
	let deleteTarget = $state<FileItem | null>(null);
	let isDeleting = $state(false);

	// Rename dialog
	let renameTarget = $state<FileItem | null>(null);
	let renameNewName = $state('');
	let isRenaming = $state(false);

	// Share Link Modal states
	let shareTarget = $state<FileItem | null>(null);
	let shareTitle = $state('');
	let shareAllowUpload = $state(false);
	let shareExpiresHours = $state<number>(0);
	let isCreatingShare = $state(false);
	let itemShareLinks = $state<SharedLink[]>([]);
	let createdShareLink = $state<SharedLink | null>(null);
	let shareQrDataUrl = $state('');
	let copySuccessToken = $state('');
	let shareError = $state('');

	// Public Upload Folder Modal states
	let showPublicUploadModal = $state(false);
	let publicUploadLink = $state<SharedLink | null>(null);
	let publicUploadQrUrl = $state('');
	let isLoadingPublicUpload = $state(false);

	// All Shared Links Manager Modal states
	let showAllLinksModal = $state(false);
	let allSharedLinks = $state<SharedLink[]>([]);
	let isLoadingAllLinks = $state(false);

	// Standalone QR Modal for existing links
	let qrPreviewLink = $state<SharedLink | null>(null);
	let qrPreviewDataUrl = $state('');

	// Direct IP Fast Upload Mode (Bypass Cloudflare Tunnel)
	// Server Tailscale IP: 100.94.177.113:8081
	let directUploadMode = $state(false);
	let directBackendUrl = $state('http://100.94.177.113:8081/api');

	// Derived: Breadcrumbs
	let breadcrumbs = $derived.by(() => {
		if (!currentPath) return [];
		const parts = currentPath.split('/').filter(Boolean);
		let acc = '';
		return parts.map((part) => {
			acc = acc ? `${acc}/${part}` : part;
			return { name: part, path: acc };
		});
	});

	// Derived: Filtered items
	let filteredItems = $derived(
		overrideItems !== null
			? overrideItems
			: items.filter((item) => item.name.toLowerCase().includes(searchQuery.toLowerCase()))
	);

	function formatBytes(bytes: number, decimals = 1): string {
		if (bytes === 0) return '0 B';
		const k = 1024;
		const dm = decimals < 0 ? 0 : decimals;
		const sizes = ['B', 'KB', 'MB', 'GB', 'TB'];
		const i = Math.floor(Math.log(bytes) / Math.log(k));
		return parseFloat((bytes / Math.pow(k, i)).toFixed(dm)) + ' ' + sizes[i];
	}

	function formatDate(timestamp: number): string {
		if (!timestamp) return '-';
		const d = new Date(timestamp);
		return d.toLocaleString('vi-VN', {
			year: 'numeric',
			month: '2-digit',
			day: '2-digit',
			hour: '2-digit',
			minute: '2-digit'
		});
	}

	async function loadDirectory(path: string = currentPath) {
		isLoading = true;
		errorMessage = '';
		try {
			const res = await fetch(`${apiBase}/storage/list?path=${encodeURIComponent(path)}`);
			const data = await res.json();
			if (!res.ok || data.status === 'error') {
				throw new Error(data.message || 'Không thể đọc thư mục');
			}
			currentPath = data.currentPath || '';
			items = data.items || [];
		} catch (err: any) {
			console.error(err);
			errorMessage = err.message || 'Lỗi kết nối khi tải danh sách tệp';
		} finally {
			isLoading = false;
		}
	}

	function navigateTo(path: string) {
		loadDirectory(path);
	}

	function navigateUp() {
		if (!currentPath) return;
		const parts = currentPath.split('/').filter(Boolean);
		parts.pop();
		const parentPath = parts.join('/');
		loadDirectory(parentPath);
	}

	function handleUploadFiles(e: Event) {
		const target = e.target as HTMLInputElement;
		if (!target.files || target.files.length === 0) return;

		const filesToUpload = Array.from(target.files);
		// Đưa toàn bộ file vào Hàng đợi (Queue) không chặn giao diện
		const uploadTargetBase = directUploadMode && directBackendUrl ? directBackendUrl : apiBase;
		transferQueue.addUploads(filesToUpload, currentPath, uploadTargetBase);

		// Tự động mở popover Queue để người dùng thấy tiến trình
		transferQueue.setOpen(true);

		// Reset input để người dùng có thể chọn lại cùng 1 file nếu muốn
		target.value = '';
	}

	async function handleCreateFolder() {
		if (!newFolderName.trim()) return;
		isCreatingFolder = true;
		try {
			const res = await fetch(`${apiBase}/storage/mkdir`, {
				method: 'POST',
				headers: { 'Content-Type': 'application/json' },
				body: JSON.stringify({
					path: currentPath,
					folderName: newFolderName.trim()
				})
			});
			const data = await res.json();
			if (!res.ok || data.status === 'error') {
				throw new Error(data.message || 'Không thể tạo thư mục');
			}
			showNewFolderModal = false;
			newFolderName = '';
			await loadDirectory(currentPath);
		} catch (err: any) {
			alert(`Lỗi tạo thư mục: ${err.message}`);
		} finally {
			isCreatingFolder = false;
		}
	}

	async function confirmDelete() {
		if (!deleteTarget) return;
		isDeleting = true;
		try {
			const res = await fetch(`${apiBase}/storage/delete?path=${encodeURIComponent(deleteTarget.path)}`, {
				method: 'DELETE'
			});
			const data = await res.json();
			if (!res.ok || data.status === 'error') {
				throw new Error(data.message || 'Xóa thất bại');
			}
			deleteTarget = null;
			await loadDirectory(currentPath);
		} catch (err: any) {
			alert(`Lỗi khi xóa: ${err.message}`);
		} finally {
			isDeleting = false;
		}
	}

	function openRenameModal(item: FileItem) {
		renameTarget = item;
		renameNewName = item.name;
	}

	async function confirmRename() {
		if (!renameTarget || !renameNewName.trim()) return;
		if (renameNewName.trim() === renameTarget.name) {
			renameTarget = null;
			return;
		}

		isRenaming = true;
		try {
			const res = await fetch(`${apiBase}/storage/rename`, {
				method: 'POST',
				headers: { 'Content-Type': 'application/json' },
				body: JSON.stringify({
					path: renameTarget.path,
					newName: renameNewName.trim()
				})
			});
			const data = await res.json();
			if (!res.ok || data.status === 'error') {
				throw new Error(data.message || 'Đổi tên thất bại');
			}
			renameTarget = null;
			renameNewName = '';
			await loadDirectory(currentPath);
		} catch (err: any) {
			alert(`Lỗi khi đổi tên: ${err.message}`);
		} finally {
			isRenaming = false;
		}
	}

	// Extraction states
	let isExtracting = $state(false);
	let extractTargetName = $state('');

	function isArchive(ext: string): boolean {
		const lower = (ext || '').toLowerCase();
		return ['zip', 'rar', '7z', 'tar', 'gz', 'bz2', 'xz'].includes(lower);
	}

	function isImage(ext: string): boolean {
		const lower = (ext || '').toLowerCase();
		return ['png', 'jpg', 'jpeg', 'gif', 'webp', 'svg', 'ico', 'bmp', 'avif'].includes(lower);
	}

	function isPdf(ext: string): boolean {
		return (ext || '').toLowerCase() === 'pdf';
	}

	function isExcel(ext: string): boolean {
		const lower = (ext || '').toLowerCase();
		return ['xlsx', 'xls', 'csv', 'ods'].includes(lower);
	}

	function isWord(ext: string): boolean {
		const lower = (ext || '').toLowerCase();
		return ['docx', 'doc', 'odt', 'rtf'].includes(lower);
	}

	function isPowerpoint(ext: string): boolean {
		const lower = (ext || '').toLowerCase();
		return ['pptx', 'ppt', 'odp'].includes(lower);
	}

	function getRawFileUrl(path: string): string {
		return `${apiBase}/storage/raw?path=${encodeURIComponent(path)}`;
	}

	async function handleExtractArchive(item: FileItem) {
		if (isExtracting) return;
		isExtracting = true;
		extractTargetName = item.name;
		try {
			const res = await fetch(`${apiBase}/storage/extract`, {
				method: 'POST',
				headers: { 'Content-Type': 'application/json' },
				body: JSON.stringify({ path: item.path })
			});
			const data = await res.json();
			if (!res.ok || data.status === 'error') {
				throw new Error(data.message || 'Giải nén thất bại');
			}
			await loadDirectory(currentPath);
		} catch (err: any) {
			alert(`Lỗi giải nén: ${err.message}`);
		} finally {
			isExtracting = false;
			extractTargetName = '';
		}
	}

	function isPreviewable(ext: string): boolean {
		const lower = ext.toLowerCase();
		const textExts = ['txt', 'log', 'json', 'yml', 'yaml', 'xml', 'md', 'env', 'properties', 'js', 'ts', 'html', 'css', 'sh', 'sql', 'csv'];
		const mediaExts = ['png', 'jpg', 'jpeg', 'gif', 'webp', 'svg', 'ico', 'bmp', 'avif', 'mp4', 'webm', 'ogg', 'mov', 'mkv', 'mp3', 'wav', 'pdf'];
		return textExts.includes(lower) || mediaExts.includes(lower);
	}

	function getShareUrl(token: string): string {
		if (typeof window === 'undefined') return `/share/${token}`;
		return `${window.location.origin}/share/${token}`;
	}

	async function copyShareUrl(token: string) {
		const url = getShareUrl(token);
		try {
			await navigator.clipboard.writeText(url);
			copySuccessToken = token;
			setTimeout(() => {
				if (copySuccessToken === token) copySuccessToken = '';
			}, 2000);
		} catch {
			prompt('Sao chép đường dẫn chia sẻ:', url);
		}
	}

	async function generateQr(url: string): Promise<string> {
		try {
			return await QRCode.toDataURL(url, {
				width: 220,
				margin: 1,
				color: { dark: '#e4e4e7', light: '#09090b' }
			});
		} catch {
			return '';
		}
	}

	async function openShareModal(item: FileItem) {
		shareTarget = item;
		shareTitle = item.name;
		shareAllowUpload = false;
		shareExpiresHours = 0;
		createdShareLink = null;
		shareQrDataUrl = '';
		shareError = '';
		itemShareLinks = [];
		try {
			const res = await fetch(`${apiBase}/share/links?path=${encodeURIComponent(item.path)}`);
			const data = await res.json();
			if (res.ok && data.status === 'success') {
				itemShareLinks = data.links || [];
				if (itemShareLinks.length > 0) {
					shareQrDataUrl = await generateQr(getShareUrl(itemShareLinks[0].token));
				}
			}
		} catch (e) {
			console.error(e);
		}
	}

	async function createShareLink() {
		if (!shareTarget) return;
		isCreatingShare = true;
		shareError = '';
		try {
			const res = await fetch(`${apiBase}/share/links`, {
				method: 'POST',
				headers: { 'Content-Type': 'application/json' },
				body: JSON.stringify({
					path: shareTarget.path,
					allowUpload: shareTarget.directory ? shareAllowUpload : false,
					title: shareTitle.trim() || shareTarget.name,
					expiresInHours: shareExpiresHours > 0 ? shareExpiresHours : null
				})
			});
			const data = await res.json();
			if (!res.ok || data.status === 'error') {
				throw new Error(data.message || 'Không thể tạo đường dẫn chia sẻ.');
			}
			createdShareLink = data.link;
			shareQrDataUrl = await generateQr(getShareUrl(data.link.token));
			itemShareLinks = [data.link, ...itemShareLinks];
		} catch (err: any) {
			shareError = err.message || 'Lỗi khi tạo link chia sẻ.';
		} finally {
			isCreatingShare = false;
		}
	}

	async function revokeShareLink(token: string) {
		try {
			const res = await fetch(`${apiBase}/share/links/${encodeURIComponent(token)}`, {
				method: 'DELETE'
			});
			if (res.ok) {
				itemShareLinks = itemShareLinks.filter((l) => l.token !== token);
				allSharedLinks = allSharedLinks.filter((l) => l.token !== token);
				if (createdShareLink?.token === token) {
					createdShareLink = null;
					shareQrDataUrl = '';
				}
			}
		} catch (e) {
			console.error(e);
		}
	}

	async function openPublicUploadModal() {
		showPublicUploadModal = true;
		isLoadingPublicUpload = true;
		publicUploadQrUrl = '';
		try {
			const res = await fetch(`${apiBase}/share/public-upload/config`);
			const data = await res.json();
			if (res.ok && data.status === 'success') {
				publicUploadLink = data.link;
				publicUploadQrUrl = await generateQr(getShareUrl(data.link.token));
				if (currentPath === '') {
					await loadDirectory('');
				}
			}
		} catch (e) {
			console.error(e);
		} finally {
			isLoadingPublicUpload = false;
		}
	}

	async function openAllLinksModal() {
		showAllLinksModal = true;
		isLoadingAllLinks = true;
		try {
			const res = await fetch(`${apiBase}/share/links`);
			const data = await res.json();
			if (res.ok && data.status === 'success') {
				allSharedLinks = data.links || [];
			}
		} catch (e) {
			console.error(e);
		} finally {
			isLoadingAllLinks = false;
		}
	}

	async function openQrForLink(link: SharedLink) {
		qrPreviewLink = link;
		qrPreviewDataUrl = await generateQr(getShareUrl(link.token));
	}

	// Tự động làm mới danh sách thư mục trên PC khi upload hoàn tất
	$effect(() => {
		if (transferQueue.completedUploadCount > 0) {
			loadDirectory(currentPath);
		}
	});

	onMount(() => {
		loadDirectory(currentPath);

		const handleUploadedEvent = (e: any) => {
			const targetPath = e.detail?.path ?? '';
			// Nếu file vừa upload vào đúng thư mục hiện tại hoặc thư mục con
			if (targetPath === currentPath) {
				loadDirectory(currentPath);
			}
		};

		// Lắng nghe sự kiện Ctrl+V / Paste ảnh từ Clipboard
		const handlePaste = (e: ClipboardEvent) => {
			// Bỏ qua nếu người dùng đang gõ trong ô input/textarea (ví dụ ô tìm kiếm hoặc modal)
			const activeTag = document.activeElement?.tagName?.toLowerCase();
			if (activeTag === 'input' || activeTag === 'textarea') {
				return;
			}

			const items = e.clipboardData?.items;
			if (!items || items.length === 0) return;

			const imageFiles: File[] = [];
			for (let i = 0; i < items.length; i++) {
				const item = items[i];
				if (item.type.startsWith('image/')) {
					const file = item.getAsFile();
					if (file) {
						// Tạo tên file có timestamp rõ ràng nếu file dán tên là image.png
						const now = new Date();
						const timestamp = `${now.getFullYear()}${String(now.getMonth() + 1).padStart(2, '0')}${String(now.getDate()).padStart(2, '0')}_${String(now.getHours()).padStart(2, '0')}${String(now.getMinutes()).padStart(2, '0')}${String(now.getSeconds()).padStart(2, '0')}`;
						const ext = file.type.split('/')[1] || 'png';
						const finalName = `clipboard_${timestamp}.${ext}`;
						const namedFile = new File([file], finalName, { type: file.type });
						imageFiles.push(namedFile);
					}
				}
			}

			if (imageFiles.length > 0) {
				e.preventDefault();
				const uploadTargetBase = directUploadMode && directBackendUrl ? directBackendUrl : apiBase;
				transferQueue.addUploads(imageFiles, currentPath, uploadTargetBase);
				transferQueue.setOpen(true);
			}
		};

		window.addEventListener('sentinel:file-uploaded', handleUploadedEvent);
		window.addEventListener('paste', handlePaste);
		return () => {
			window.removeEventListener('sentinel:file-uploaded', handleUploadedEvent);
			window.removeEventListener('paste', handlePaste);
		};
	});
</script>
<div class="space-y-5 animate-fadeIn">
	<!-- TOP TOOLBAR & ACTION HEADER -->
	{#if showToolbar}
	<div class="bg-zinc-900/40 backdrop-blur-md border border-zinc-800/80 rounded-2xl p-4 flex flex-col md:flex-row justify-between items-stretch md:items-center gap-4 shadow-xl">
		<!-- Breadcrumbs Navigation -->
		<div class="flex items-center gap-1.5 overflow-x-auto text-sm py-1">
			<button
				onclick={() => navigateTo('')}
				class="flex items-center gap-1.5 px-2.5 py-1.5 rounded-xl hover:bg-zinc-800 text-zinc-300 hover:text-white transition-all cursor-pointer font-bold text-xs"
				title="Thư mục gốc"
			>
				<svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" stroke-width="2" stroke="currentColor" class="w-4 h-4 text-indigo-400">
					<path stroke-linecap="round" stroke-linejoin="round" d="m2.25 12 8.954-8.955c.44-.439 1.152-.439 1.591 0L21.75 12M4.5 9.75v10.125c0 .621.504 1.125 1.125 1.125H9.75v-4.875c0-.621.504-1.125 1.125-1.125h2.25c.621 0 1.125.504 1.125 1.125V21h4.125c.621 0 1.125-.504 1.125-1.125V9.75M8.25 21h8.25" />
				</svg>
				Root
			</button>

			{#if currentPath}
				<span class="text-zinc-600">/</span>
				{#each breadcrumbs as crumb, i}
					<button
						onclick={() => navigateTo(crumb.path)}
						class="px-2 py-1 rounded-lg hover:bg-zinc-800 transition-all cursor-pointer text-xs {i === breadcrumbs.length - 1 ? 'text-indigo-400 font-bold bg-indigo-500/10' : 'text-zinc-400 hover:text-zinc-200'}"
					>
						{crumb.name}
					</button>
					{#if i < breadcrumbs.length - 1}
						<span class="text-zinc-600">/</span>
					{/if}
				{/each}
			{/if}
		</div>

		<!-- Action Buttons & Search -->
		<div class="flex flex-wrap items-center gap-2.5 justify-end">
			<!-- Search Bar -->
			<div class="relative w-full sm:w-56">
				<input
					type="text"
					placeholder="Tìm tệp tin..."
					bind:value={searchQuery}
					class="w-full bg-zinc-950/70 border border-zinc-800 text-zinc-200 placeholder-zinc-500 rounded-xl pl-9 pr-3 py-1.5 text-xs focus:outline-none focus:ring-1 focus:ring-indigo-500"
				/>
				<svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" stroke-width="2" stroke="currentColor" class="w-3.5 h-3.5 text-zinc-500 absolute left-3 top-2.5">
					<path stroke-linecap="round" stroke-linejoin="round" d="m21 21-5.197-5.197m0 0A7.5 7.5 0 1 0 5.196 5.196a7.5 7.5 0 0 0 10.637 10.636Z" />
				</svg>
			</div>

			<!-- Toggle View Mode -->
			<div class="flex bg-zinc-950/80 border border-zinc-800/80 rounded-xl p-0.5">
				<button
					onclick={() => (viewMode = 'table')}
					class="p-1.5 rounded-lg transition-all cursor-pointer {viewMode === 'table' ? 'bg-zinc-800 text-indigo-400 shadow' : 'text-zinc-500 hover:text-zinc-300'}"
					title="Dạng bảng"
				>
					<svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" stroke-width="2" stroke="currentColor" class="w-4 h-4">
						<path stroke-linecap="round" stroke-linejoin="round" d="M3.75 6.75h16.5M3.75 12h16.5m-16.5 5.25h16.5" />
					</svg>
				</button>
				<button
					onclick={() => (viewMode = 'grid')}
					class="p-1.5 rounded-lg transition-all cursor-pointer {viewMode === 'grid' ? 'bg-zinc-800 text-indigo-400 shadow' : 'text-zinc-500 hover:text-zinc-300'}"
					title="Dạng lưới"
				>
					<svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" stroke-width="2" stroke="currentColor" class="w-4 h-4">
						<path stroke-linecap="round" stroke-linejoin="round" d="M3.75 6A2.25 2.25 0 0 1 6 3.75h2.25A2.25 2.25 0 0 1 10.5 6v2.25a2.25 2.25 0 0 1-2.25 2.25H6a2.25 2.25 0 0 1-2.25-2.25V6ZM3.75 15.75A2.25 2.25 0 0 1 6 13.5h2.25a2.25 2.25 0 0 1 2.25 2.25V18a2.25 2.25 0 0 1-2.25 2.25H6A2.25 2.25 0 0 1 3.75 18v-2.25ZM13.5 6a2.25 2.25 0 0 1 2.25-2.25H18A2.25 2.25 0 0 1 20.25 6v2.25A2.25 2.25 0 0 1 18 10.5h-2.25a2.25 2.25 0 0 1-2.25-2.25V6ZM13.5 15.75a2.25 2.25 0 0 1 2.25-2.25H18a2.25 2.25 0 0 1 2.25 2.25V18A2.25 2.25 0 0 1 18 20.25h-2.25A2.25 2.25 0 0 1 13.5 18v-2.25Z" />
					</svg>
				</button>
			</div>

			<!-- Back Button -->
			{#if currentPath}
				<button
					onclick={navigateUp}
					class="px-3 py-1.5 rounded-xl bg-zinc-800/80 hover:bg-zinc-700 text-zinc-300 text-xs font-semibold transition-all flex items-center gap-1.5 cursor-pointer"
					title="Lên thư mục cha"
				>
					<svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" stroke-width="2" stroke="currentColor" class="w-3.5 h-3.5">
						<path stroke-linecap="round" stroke-linejoin="round" d="M9 15 3 9m0 0 6-6M3 9h12a6 6 0 0 1 0 12h-3" />
					</svg>
					Quay lại
				</button>
			{/if}

			<!-- Direct IP Fast Upload Toggle -->
			<button
				onclick={() => (directUploadMode = !directUploadMode)}
				class="px-2.5 py-1.5 rounded-xl border text-xs font-semibold transition-all flex items-center gap-1.5 cursor-pointer {directUploadMode ? 'bg-emerald-950/40 border-emerald-500/40 text-emerald-300 shadow-sm shadow-emerald-950' : 'bg-zinc-800/60 border-zinc-700/50 text-zinc-400 hover:text-zinc-200'}"
				title={directUploadMode ? 'Đang gửi trực tiếp đến IP 100.94.177.113:8081 (Tốc độ LAN/Tailscale tối đa)' : 'Đang gửi qua Cloudflare Tunnel'}
			>
				<span class="w-2 h-2 rounded-full {directUploadMode ? 'bg-emerald-400 animate-pulse' : 'bg-zinc-500'}"></span>
				<span>{directUploadMode ? 'Gửi qua IP trực tiếp' : 'Gửi qua Tunnel'}</span>
			</button>

			<!-- Public Upload Folder Button -->
			<button
				onclick={openPublicUploadModal}
				class="px-3 py-1.5 rounded-xl bg-emerald-600/20 hover:bg-emerald-600/30 text-emerald-300 text-xs font-semibold transition-all flex items-center gap-1.5 cursor-pointer border border-emerald-500/30 shadow"
				title="Mở đường dẫn thư mục tải lên công khai cho mọi người"
			>
				<svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" stroke-width="2" stroke="currentColor" class="w-3.5 h-3.5 text-emerald-400">
					<path stroke-linecap="round" stroke-linejoin="round" d="M12 16.5V9.75m0 0 3 3m-3-3-3 3M6.75 19.5a4.5 4.5 0 0 1-1.41-8.775 5.25 5.25 0 0 1 10.233-2.33 3 3 0 0 1 3.758 3.848A3.752 3.752 0 0 1 18 19.5H6.75Z" />
				</svg>
				<span>Upload công khai</span>
			</button>

			<!-- Manage Shared Links Button -->
			<button
				onclick={openAllLinksModal}
				class="px-3 py-1.5 rounded-xl bg-zinc-800 hover:bg-zinc-700 text-sky-300 text-xs font-semibold transition-all flex items-center gap-1.5 cursor-pointer border border-zinc-700/60 shadow"
				title="Quản lý tất cả các đường dẫn đã chia sẻ"
			>
				<svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" stroke-width="2" stroke="currentColor" class="w-3.5 h-3.5">
					<path stroke-linecap="round" stroke-linejoin="round" d="M13.19 8.688a4.5 4.5 0 0 1 1.242 7.244l-4.5 4.5a4.5 4.5 0 0 1-6.364-6.364l1.757-1.757m13.35-.622 1.757-1.757a4.5 4.5 0 0 0-6.364-6.364l-4.5 4.5a4.5 4.5 0 0 0 1.242 7.244" />
				</svg>
				<span>Link chia sẻ</span>
			</button>

			<!-- New Folder Button -->
			<button
				onclick={() => (showNewFolderModal = true)}
				class="px-3 py-1.5 rounded-xl bg-zinc-800 hover:bg-zinc-700 text-zinc-200 text-xs font-semibold transition-all flex items-center gap-1.5 cursor-pointer border border-zinc-700/60 shadow"
			>
				<svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" stroke-width="2" stroke="currentColor" class="w-3.5 h-3.5 text-amber-400">
					<path stroke-linecap="round" stroke-linejoin="round" d="M12 10.5v6m3-3H9m4.06-7.19-2.12-2.12a1.5 1.5 0 0 0-1.061-.44H4.5A2.25 2.25 0 0 0 2.25 6v12a2.25 2.25 0 0 0 2.25 2.25h15A2.25 2.25 0 0 0 21.75 18V9a2.25 2.25 0 0 0-2.25-2.25h-5.379a1.5 1.5 0 0 1-1.06-.44Z" />
				</svg>
				Thư mục mới
			</button>

			<!-- DESKTOP UPLOAD BUTTON (hidden on mobile, uses chunk queue) -->
			<input
				type="file"
				multiple
				bind:this={fileInputRef}
				onchange={handleUploadFiles}
				class="hidden"
			/>
			<button
				onclick={() => fileInputRef.click()}
				class="hidden md:flex px-3.5 py-1.5 rounded-xl bg-indigo-600 hover:bg-indigo-500 text-white text-xs font-bold transition-all items-center gap-1.5 cursor-pointer shadow-lg shadow-indigo-950/50 hover:scale-105 active:scale-95"
				title="Thêm tệp tin vào hàng đợi tải lên (Desktop)"
			>
				<svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" stroke-width="2.5" stroke="currentColor" class="w-3.5 h-3.5">
					<path stroke-linecap="round" stroke-linejoin="round" d="M3 16.5v2.25A2.25 2.25 0 0 0 5.25 21h13.5A2.25 2.25 0 0 0 21.75 18.75V16.5m-13.5-9L12 3m0 0 4.5 4.5M12 3v13.5" />
				</svg>
				Tải lên
			</button>

			<!-- MOBILE UPLOAD BUTTON (visible only on mobile, dedicated direct upload modal) -->
			<button
				onclick={() => (showMobileUploadModal = true)}
				class="md:hidden px-3.5 py-1.5 rounded-xl bg-indigo-600 hover:bg-indigo-500 text-white text-xs font-bold transition-all flex items-center gap-1.5 cursor-pointer shadow-lg shadow-indigo-950/50 active:scale-95"
				title="Tải tệp tin từ điện thoại"
			>
				<span class="text-xs">📱</span>
				Tải lên
			</button>
		</div>
	</div>
	{/if}

	<!-- ERROR BANNER -->
	{#if errorMessage}
		<div class="bg-rose-950/40 border border-rose-800/80 text-rose-300 p-4 rounded-xl flex items-center gap-3 text-xs">
			<svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" stroke-width="2" stroke="currentColor" class="w-5 h-5 shrink-0 text-rose-400">
				<path stroke-linecap="round" stroke-linejoin="round" d="M12 9v3.75m9-.75a9 9 0 1 1-18 0 9 9 0 0 1 18 0Zm-9 3.75h.008v.008H12v-.008Z" />
			</svg>
			<span>{errorMessage}</span>
		</div>
	{/if}

	<!-- CONTENT VIEW -->
	{#if isLoading}
		<div class="p-16 flex flex-col items-center justify-center space-y-3">
			<svg class="animate-spin h-7 w-7 text-indigo-500" xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24">
				<circle class="opacity-25" cx="12" cy="12" r="10" stroke="currentColor" stroke-width="4"></circle>
				<path class="opacity-75" fill="currentColor" d="M4 12a8 8 0 018-8V0C5.373 0 0 5.373 0 12h4zm2 5.291A7.962 7.962 0 014 12H0c0 3.042 1.135 5.824 3 7.938l3-2.647z"></path>
			</svg>
			<span class="text-zinc-500 text-xs font-semibold">Đang nạp tệp tin từ máy chủ...</span>
		</div>
	{:else if filteredItems.length === 0}
		<div class="text-center py-20 bg-zinc-900/10 border border-dashed border-zinc-800/80 rounded-2xl space-y-3">
			<svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" stroke-width="1.5" stroke="currentColor" class="w-12 h-12 text-zinc-600 mx-auto">
				<path stroke-linecap="round" stroke-linejoin="round" d="M2.25 12.75V12A2.25 2.25 0 0 1 4.5 9.75h15A2.25 2.25 0 0 1 21.75 12v.75m-8.69-6.44-2.12-2.12a1.5 1.5 0 0 0-1.061-.44H4.5A2.25 2.25 0 0 0 2.25 6v12a2.25 2.25 0 0 0 2.25 2.25h15A2.25 2.25 0 0 0 21.75 18V9a2.25 2.25 0 0 0-2.25-2.25h-5.379a1.5 1.5 0 0 1-1.06-.44Z" />
			</svg>
			<h4 class="text-zinc-400 font-bold text-sm">Thư mục hiện tại đang trống</h4>
			<p class="text-xs text-zinc-500 max-w-sm mx-auto">Chưa có tệp tin hoặc thư mục nào tại đường dẫn này. Bấm nút <b>Tải lên</b> hoặc <b>Thư mục mới</b> để bắt đầu.</p>
		</div>
	{:else if viewMode === 'table'}
		<!-- TABLE VIEW -->
		<div class="bg-zinc-900/30 border border-zinc-800/80 rounded-2xl overflow-hidden shadow-xl">
			<div class="overflow-x-auto">
				<table class="w-full text-left text-xs text-zinc-300">
					<thead class="bg-zinc-950/70 text-zinc-500 font-semibold uppercase tracking-wider border-b border-zinc-800/60">
						<tr>
							<th class="py-3 px-4">Tên tệp</th>
							<th class="py-3 px-4 w-32">Kích thước</th>
							<th class="py-3 px-4 w-44">Thời gian sửa đổi</th>
							<th class="py-3 px-4 w-36 text-right">Thao tác</th>
						</tr>
					</thead>
					<tbody class="divide-y divide-zinc-800/40">
						{#each filteredItems as item}
							<tr class="hover:bg-zinc-800/30 transition-colors group">
								<td class="py-3 px-4 font-medium flex items-center gap-3">
									{#if item.directory}
										<div class="p-2 rounded-xl bg-amber-500/10 text-amber-400 shrink-0">
											<svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" stroke-width="2" stroke="currentColor" class="w-4 h-4">
												<path stroke-linecap="round" stroke-linejoin="round" d="M2.25 12.75V12A2.25 2.25 0 0 1 4.5 9.75h15A2.25 2.25 0 0 1 21.75 12v.75m-8.69-6.44-2.12-2.12a1.5 1.5 0 0 0-1.061-.44H4.5A2.25 2.25 0 0 0 2.25 6v12a2.25 2.25 0 0 0 2.25 2.25h15A2.25 2.25 0 0 0 21.75 18V9a2.25 2.25 0 0 0-2.25-2.25h-5.379a1.5 1.5 0 0 1-1.06-.44Z" />
											</svg>
										</div>
										<button
											onclick={() => navigateTo(item.path)}
											class="text-zinc-200 hover:text-amber-300 font-semibold text-left truncate cursor-pointer transition-colors max-w-md"
										>
											{item.name}
										</button>
									{:else}
										{#if isImage(item.extension)}
											<div class="w-8 h-8 rounded-lg overflow-hidden bg-zinc-950 border border-zinc-800 shrink-0 flex items-center justify-center">
												<img
													src={getRawFileUrl(item.path)}
													alt={item.name}
													loading="lazy"
													class="w-full h-full object-cover"
													onerror={(e) => {
														const target = e.currentTarget as HTMLImageElement;
														target.style.display = 'none';
													}}
												/>
											</div>
										{:else if isPdf(item.extension)}
											<div class="px-2 py-1 rounded-lg bg-rose-500/15 text-rose-400 border border-rose-500/20 font-bold text-[10px] shrink-0 font-mono tracking-wider">
												PDF
											</div>
										{:else if isExcel(item.extension)}
											<div class="px-2 py-1 rounded-lg bg-emerald-500/15 text-emerald-400 border border-emerald-500/20 font-bold text-[10px] shrink-0 font-mono tracking-wider">
												XLS
											</div>
										{:else if isWord(item.extension)}
											<div class="px-2 py-1 rounded-lg bg-blue-500/15 text-blue-400 border border-blue-500/20 font-bold text-[10px] shrink-0 font-mono tracking-wider">
												DOC
											</div>
										{:else if isPowerpoint(item.extension)}
											<div class="px-2 py-1 rounded-lg bg-orange-500/15 text-orange-400 border border-orange-500/20 font-bold text-[10px] shrink-0 font-mono tracking-wider">
												PPT
											</div>
										{:else if isArchive(item.extension)}
											<div class="px-2 py-1 rounded-lg bg-amber-500/15 text-amber-400 border border-amber-500/20 font-bold text-[10px] shrink-0 font-mono tracking-wider">
												ZIP
											</div>
										{:else}
											<div class="p-2 rounded-xl bg-indigo-500/10 text-indigo-400 shrink-0">
												<svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" stroke-width="2" stroke="currentColor" class="w-4 h-4">
													<path stroke-linecap="round" stroke-linejoin="round" d="M19.5 14.25v-2.625a3.375 3.375 0 0 0-3.375-3.375h-1.5A1.125 1.125 0 0 1 13.5 7.125v-1.5a3.375 3.375 0 0 0-3.375-3.375H8.25m2.25 0H5.625c-.621 0-1.125.504-1.125 1.125v17.25c0 .621.504 1.125 1.125 1.125h12.75c.621 0 1.125-.504 1.125-1.125V11.25a9 9 0 0 0-9-9Z" />
												</svg>
											</div>
										{/if}
										<span class="text-zinc-300 font-normal truncate max-w-md">{item.name}</span>
									{/if}
								</td>
								<td class="py-3 px-4 font-mono text-zinc-400">
									{item.directory ? '-' : formatBytes(item.size)}
								</td>
								<td class="py-3 px-4 text-zinc-400 font-mono text-[11px]">
									{formatDate(item.lastModified)}
								</td>
								<td class="py-3 px-4 text-right">
									<div class="flex items-center justify-end gap-1.5 opacity-80 group-hover:opacity-100 transition-opacity">
										{#if !item.directory}
											{#if isArchive(item.extension)}
												<button
													onclick={() => handleExtractArchive(item)}
													disabled={isExtracting}
													class="p-1.5 text-amber-400 hover:text-amber-300 hover:bg-amber-600/10 rounded-lg transition-colors cursor-pointer disabled:opacity-50"
													title="Giải nén tệp zip/rar"
												>
													{#if isExtracting && extractTargetName === item.name}
														<svg class="animate-spin w-4 h-4 text-amber-400" xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24">
															<circle class="opacity-25" cx="12" cy="12" r="10" stroke="currentColor" stroke-width="4"></circle>
															<path class="opacity-75" fill="currentColor" d="M4 12a8 8 0 018-8V0C5.373 0 0 5.373 0 12h4zm2 5.291A7.962 7.962 0 014 12H0c0 3.042 1.135 5.824 3 7.938l3-2.647z"></path>
														</svg>
													{:else}
														<svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" stroke-width="2" stroke="currentColor" class="w-4 h-4">
															<path stroke-linecap="round" stroke-linejoin="round" d="m20.25 7.5-.625 10.632a2.25 2.25 0 0 1-2.247 2.118H6.622a2.25 2.25 0 0 1-2.247-2.118L3.75 7.5M10 11.25h4M3.375 7.5h17.25c.621 0 1.125-.504 1.125-1.125v-1.5c0-.621-.504-1.125-1.125-1.125H3.375c-.621 0-1.125.504-1.125 1.125v1.5c0 .621.504 1.125 1.125 1.125Z" />
														</svg>
													{/if}
												</button>
											{/if}
											{#if isPreviewable(item.extension)}
												<button
													onclick={() => onpreview(item)}
													class="p-1.5 text-zinc-400 hover:text-indigo-300 hover:bg-indigo-600/10 rounded-lg transition-colors cursor-pointer"
													title="Xem trước"
												>
													<svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" stroke-width="2" stroke="currentColor" class="w-4 h-4">
														<path stroke-linecap="round" stroke-linejoin="round" d="M2.036 12.322a1.012 1.012 0 0 1 0-.639C3.423 7.51 7.36 4.5 12 4.5c4.638 0 8.573 3.007 9.963 7.178.07.207.07.431 0 .639C20.577 16.49 16.64 19.5 12 19.5c-4.638 0-8.573-3.007-9.964-7.178Z" />
														<path stroke-linecap="round" stroke-linejoin="round" d="M15 12a3 3 0 1 1-6 0 3 3 0 0 1 6 0Z" />
													</svg>
												</button>
											{/if}
											<button
												onclick={() => ondownload(item)}
												class="p-1.5 text-zinc-400 hover:text-cyan-300 hover:bg-cyan-600/10 rounded-lg transition-colors cursor-pointer"
												title="Tải xuống tệp tin"
											>
												<svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" stroke-width="2" stroke="currentColor" class="w-4 h-4">
													<path stroke-linecap="round" stroke-linejoin="round" d="M3 16.5v2.25A2.25 2.25 0 0 0 5.25 21h13.5A2.25 2.25 0 0 0 21.75 18.75V16.5M16.5 12 12 16.5m0 0L7.5 12m4.5 4.5V3" />
												</svg>
											</button>
										{/if}

										<button
											onclick={() => openShareModal(item)}
											class="p-1.5 text-zinc-400 hover:text-sky-300 hover:bg-sky-600/10 rounded-lg transition-colors cursor-pointer"
											title="Chia sẻ bằng đường dẫn"
										>
											<svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" stroke-width="2" stroke="currentColor" class="w-4 h-4">
												<path stroke-linecap="round" stroke-linejoin="round" d="M7.217 10.907a2.25 2.25 0 1 0 0 2.186m0-2.186c.18.324.283.696.283 1.093s-.103.77-.283 1.093m0-2.186 9.566-5.314m-9.566 7.5 9.566 5.314m0 0a2.25 2.25 0 1 0 3.935 2.186 2.25 2.25 0 0 0-3.935-2.186Zm0-12.814a2.25 2.25 0 1 0 3.933-2.185 2.25 2.25 0 0 0-3.933 2.185Z" />
											</svg>
										</button>

										<button
											onclick={() => openRenameModal(item)}
											class="p-1.5 text-zinc-400 hover:text-amber-300 hover:bg-amber-600/10 rounded-lg transition-colors cursor-pointer"
											title="Đổi tên"
										>
											<svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" stroke-width="2" stroke="currentColor" class="w-4 h-4">
												<path stroke-linecap="round" stroke-linejoin="round" d="m16.862 4.487 1.687-1.688a1.875 1.875 0 1 1 2.652 2.652L10.582 16.07a4.5 4.5 0 0 1-1.897 1.13L6 18l.8-2.685a4.5 4.5 0 0 1 1.13-1.897l8.932-8.931Zm0 0L19.5 7.125M18 14v4.75A2.25 2.25 0 0 1 15.75 21H5.25A2.25 2.25 0 0 1 3 18.75V8.25A2.25 2.25 0 0 1 5.25 6H10" />
											</svg>
										</button>

										<button
											onclick={() => (deleteTarget = item)}
											class="p-1.5 text-zinc-500 hover:text-rose-400 hover:bg-rose-600/10 rounded-lg transition-colors cursor-pointer"
											title="Xóa"
										>
											<svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" stroke-width="2" stroke="currentColor" class="w-4 h-4">
												<path stroke-linecap="round" stroke-linejoin="round" d="m14.74 9-.346 9m-4.788 0L9.26 9m9.968-3.21c.342.052.682.107 1.022.166m-1.022-.165L18.16 19.673a2.25 2.25 0 0 1-2.244 2.077H8.084a2.25 2.25 0 0 1-2.244-2.077L4.772 5.79m14.456 0a48.108 48.108 0 0 0-3.478-.397m-12 .562c.34-.059.68-.114 1.022-.165m0 0a48.11 48.11 0 0 1 3.478-.397m7.5 0v-.916c0-1.18-.91-2.164-2.09-2.201a51.964 51.964 0 0 0-3.32 0c-1.18.037-2.09 1.022-2.09 2.201v.916m7.5 0a48.667 48.667 0 0 0-7.5 0" />
											</svg>
										</button>
									</div>
								</td>
							</tr>
						{/each}
					</tbody>
				</table>
			</div>
		</div>
	{:else}
		<!-- GRID VIEW -->
		<div class="grid grid-cols-2 sm:grid-cols-3 md:grid-cols-4 lg:grid-cols-6 gap-4">
			{#each filteredItems as item}
				<div class="bg-zinc-900/40 border border-zinc-800/80 rounded-2xl p-4 flex flex-col justify-between hover:border-zinc-700 transition-all group relative">
					{#if item.directory}
						<button
							onclick={() => navigateTo(item.path)}
							class="flex flex-col items-center text-center space-y-2 cursor-pointer w-full"
						>
							<div class="p-3 rounded-2xl bg-amber-500/10 text-amber-400 group-hover:scale-110 transition-transform">
								<svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" stroke-width="2" stroke="currentColor" class="w-8 h-8">
									<path stroke-linecap="round" stroke-linejoin="round" d="M2.25 12.75V12A2.25 2.25 0 0 1 4.5 9.75h15A2.25 2.25 0 0 1 21.75 12v.75m-8.69-6.44-2.12-2.12a1.5 1.5 0 0 0-1.061-.44H4.5A2.25 2.25 0 0 0 2.25 6v12a2.25 2.25 0 0 0 2.25 2.25h15A2.25 2.25 0 0 0 21.75 18V9a2.25 2.25 0 0 0-2.25-2.25h-5.379a1.5 1.5 0 0 1-1.06-.44Z" />
								</svg>
							</div>
							<span class="text-xs font-semibold text-zinc-200 truncate w-full group-hover:text-amber-300 transition-colors">
								{item.name}
							</span>
							<span class="text-[10px] text-zinc-500">Thư mục</span>
						</button>
					{:else}
						<div class="flex flex-col items-center text-center space-y-2 w-full">
							{#if isImage(item.extension)}
								<!-- Thumbnail Xem Trước Cho File Hình Ảnh -->
								<button
									onclick={() => onpreview(item)}
									class="w-full h-28 rounded-xl overflow-hidden bg-zinc-950/80 border border-zinc-800/80 flex items-center justify-center group-hover:border-indigo-500/50 transition-all cursor-pointer relative shadow-inner"
									title="Xem trước ảnh"
								>
									<img
										src={getRawFileUrl(item.path)}
										alt={item.name}
										loading="lazy"
										class="w-full h-full object-cover group-hover:scale-105 transition-transform duration-300"
										onerror={(e) => {
											const target = e.currentTarget as HTMLImageElement;
											target.style.display = 'none';
										}}
									/>
									<div class="absolute inset-0 bg-black/20 opacity-0 group-hover:opacity-100 transition-opacity flex items-center justify-center">
										<span class="p-1.5 rounded-full bg-black/60 text-white backdrop-blur-sm">
											<svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" stroke-width="2" stroke="currentColor" class="w-4 h-4">
												<path stroke-linecap="round" stroke-linejoin="round" d="m21 21-5.197-5.197m0 0A7.5 7.5 0 1 0 5.196 5.196a7.5 7.5 0 0 0 10.637 10.636ZM10.5 7.5v6m3-3h-6" />
											</svg>
										</span>
									</div>
								</button>
							{:else if isPdf(item.extension)}
								<div class="w-16 h-16 rounded-2xl bg-rose-500/10 border border-rose-500/20 text-rose-400 flex flex-col items-center justify-center group-hover:scale-110 transition-transform shadow-lg shadow-rose-950/20">
									<svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" stroke-width="1.8" stroke="currentColor" class="w-7 h-7">
										<path stroke-linecap="round" stroke-linejoin="round" d="M19.5 14.25v-2.625a3.375 3.375 0 0 0-3.375-3.375h-1.5A1.125 1.125 0 0 1 13.5 7.125v-1.5a3.375 3.375 0 0 0-3.375-3.375H8.25m2.25 0H5.625c-.621 0-1.125.504-1.125 1.125v17.25c0 .621.504 1.125 1.125 1.125h12.75c.621 0 1.125-.504 1.125-1.125V11.25a9 9 0 0 0-9-9Z" />
									</svg>
									<span class="text-[9px] font-bold font-mono tracking-wider -mt-0.5">PDF</span>
								</div>
							{:else if isExcel(item.extension)}
								<div class="w-16 h-16 rounded-2xl bg-emerald-500/10 border border-emerald-500/20 text-emerald-400 flex flex-col items-center justify-center group-hover:scale-110 transition-transform shadow-lg shadow-emerald-950/20">
									<svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" stroke-width="1.8" stroke="currentColor" class="w-7 h-7">
										<path stroke-linecap="round" stroke-linejoin="round" d="M3.75 6A2.25 2.25 0 0 1 6 3.75h2.25A2.25 2.25 0 0 1 10.5 6v2.25a2.25 2.25 0 0 1-2.25 2.25H6a2.25 2.25 0 0 1-2.25-2.25V6ZM3.75 15.75A2.25 2.25 0 0 1 6 13.5h2.25a2.25 2.25 0 0 1 2.25 2.25V18a2.25 2.25 0 0 1-2.25 2.25H6A2.25 2.25 0 0 1 3.75 18v-2.25ZM13.5 6a2.25 2.25 0 0 1 2.25-2.25H18A2.25 2.25 0 0 1 20.25 6v2.25A2.25 2.25 0 0 1 18 10.5h-2.25a2.25 2.25 0 0 1-2.25-2.25V6ZM13.5 15.75a2.25 2.25 0 0 1 2.25-2.25H18a2.25 2.25 0 0 1 2.25 2.25V18A2.25 2.25 0 0 1 18 20.25h-2.25A2.25 2.25 0 0 1 13.5 18v-2.25Z" />
									</svg>
									<span class="text-[9px] font-bold font-mono tracking-wider -mt-0.5">EXCEL</span>
								</div>
							{:else if isWord(item.extension)}
								<div class="w-16 h-16 rounded-2xl bg-blue-500/10 border border-blue-500/20 text-blue-400 flex flex-col items-center justify-center group-hover:scale-110 transition-transform shadow-lg shadow-blue-950/20">
									<svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" stroke-width="1.8" stroke="currentColor" class="w-7 h-7">
										<path stroke-linecap="round" stroke-linejoin="round" d="M19.5 14.25v-2.625a3.375 3.375 0 0 0-3.375-3.375h-1.5A1.125 1.125 0 0 1 13.5 7.125v-1.5a3.375 3.375 0 0 0-3.375-3.375H8.25m0 12.75h7.5m-7.5 3H12M10.5 2.25H5.625c-.621 0-1.125.504-1.125 1.125v17.25c0 .621.504 1.125 1.125 1.125h12.75c.621 0 1.125-.504 1.125-1.125V11.25a9 9 0 0 0-9-9Z" />
									</svg>
									<span class="text-[9px] font-bold font-mono tracking-wider -mt-0.5">WORD</span>
								</div>
							{:else if isPowerpoint(item.extension)}
								<div class="w-16 h-16 rounded-2xl bg-orange-500/10 border border-orange-500/20 text-orange-400 flex flex-col items-center justify-center group-hover:scale-110 transition-transform shadow-lg shadow-orange-950/20">
									<svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" stroke-width="1.8" stroke="currentColor" class="w-7 h-7">
										<path stroke-linecap="round" stroke-linejoin="round" d="M3.75 3v11.25A2.25 2.25 0 0 0 6 16.5h2.25M3.75 3h-1.5m1.5 0h16.5m0 0h1.5m-1.5 0v11.25A2.25 2.25 0 0 1 18 16.5h-2.25m-7.5 0h7.5m-7.5 0-1 3m8.5-3 1 3m0 0 .5 1.5m-.5-1.5h-9.5m0 0-.5 1.5M9 11.25v1.5M12 9v3.75m3-6v6" />
									</svg>
									<span class="text-[9px] font-bold font-mono tracking-wider -mt-0.5">PPT</span>
								</div>
							{:else if isArchive(item.extension)}
								<div class="w-16 h-16 rounded-2xl bg-amber-500/10 border border-amber-500/20 text-amber-400 flex flex-col items-center justify-center group-hover:scale-110 transition-transform shadow-lg shadow-amber-950/20">
									<svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" stroke-width="1.8" stroke="currentColor" class="w-7 h-7">
										<path stroke-linecap="round" stroke-linejoin="round" d="m20.25 7.5-.625 10.632a2.25 2.25 0 0 1-2.247 2.118H6.622a2.25 2.25 0 0 1-2.247-2.118L3.75 7.5M10 11.25h4M3.375 7.5h17.25c.621 0 1.125-.504 1.125-1.125v-1.5c0-.621-.504-1.125-1.125-1.125H3.375c-.621 0-1.125.504-1.125 1.125v1.5c0 .621.504 1.125 1.125 1.125Z" />
									</svg>
									<span class="text-[9px] font-bold font-mono tracking-wider -mt-0.5">ZIP</span>
								</div>
							{:else}
								<div class="p-3.5 rounded-2xl bg-indigo-500/10 text-indigo-400 group-hover:scale-110 transition-transform">
									<svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" stroke-width="2" stroke="currentColor" class="w-8 h-8">
										<path stroke-linecap="round" stroke-linejoin="round" d="M19.5 14.25v-2.625a3.375 3.375 0 0 0-3.375-3.375h-1.5A1.125 1.125 0 0 1 13.5 7.125v-1.5a3.375 3.375 0 0 0-3.375-3.375H8.25m2.25 0H5.625c-.621 0-1.125.504-1.125 1.125v17.25c0 .621.504 1.125 1.125 1.125h12.75c.621 0 1.125-.504 1.125-1.125V11.25a9 9 0 0 0-9-9Z" />
									</svg>
								</div>
							{/if}

							<span class="text-xs font-medium text-zinc-200 truncate w-full" title={item.name}>
								{item.name}
							</span>
							<span class="text-[10px] text-zinc-500 font-mono">{formatBytes(item.size)}</span>
						</div>
					{/if}

					<!-- Quick Action Hover Menu -->
					<div class="mt-3 pt-2 border-t border-zinc-800/60 flex items-center justify-center gap-2">
						{#if !item.directory}
							{#if isArchive(item.extension)}
								<button
									onclick={() => handleExtractArchive(item)}
									disabled={isExtracting}
									class="p-1 text-amber-400 hover:text-amber-300 rounded cursor-pointer disabled:opacity-50"
									title="Giải nén tệp zip/rar"
								>
									{#if isExtracting && extractTargetName === item.name}
										<svg class="animate-spin w-3.5 h-3.5 text-amber-400" xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24">
											<circle class="opacity-25" cx="12" cy="12" r="10" stroke="currentColor" stroke-width="4"></circle>
											<path class="opacity-75" fill="currentColor" d="M4 12a8 8 0 018-8V0C5.373 0 0 5.373 0 12h4zm2 5.291A7.962 7.962 0 014 12H0c0 3.042 1.135 5.824 3 7.938l3-2.647z"></path>
										</svg>
									{:else}
										<svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" stroke-width="2" stroke="currentColor" class="w-3.5 h-3.5">
											<path stroke-linecap="round" stroke-linejoin="round" d="m20.25 7.5-.625 10.632a2.25 2.25 0 0 1-2.247 2.118H6.622a2.25 2.25 0 0 1-2.247-2.118L3.75 7.5M10 11.25h4M3.375 7.5h17.25c.621 0 1.125-.504 1.125-1.125v-1.5c0-.621-.504-1.125-1.125-1.125H3.375c-.621 0-1.125.504-1.125 1.125v1.5c0 .621.504 1.125 1.125 1.125Z" />
										</svg>
									{/if}
								</button>
							{/if}
							{#if isPreviewable(item.extension)}
								<button
									onclick={() => onpreview(item)}
									class="p-1 text-zinc-400 hover:text-indigo-300 rounded cursor-pointer"
									title="Xem trước"
								>
									<svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" stroke-width="2" stroke="currentColor" class="w-3.5 h-3.5">
										<path stroke-linecap="round" stroke-linejoin="round" d="M2.036 12.322a1.012 1.012 0 0 1 0-.639C3.423 7.51 7.36 4.5 12 4.5c4.638 0 8.573 3.007 9.963 7.178.07.207.07.431 0 .639C20.577 16.49 16.64 19.5 12 19.5c-4.638 0-8.573-3.007-9.964-7.178Z" />
										<path stroke-linecap="round" stroke-linejoin="round" d="M15 12a3 3 0 1 1-6 0 3 3 0 0 1 6 0Z" />
									</svg>
								</button>
							{/if}
							<button
								onclick={() => ondownload(item)}
								class="p-1 text-zinc-400 hover:text-cyan-300 rounded cursor-pointer"
								title="Tải xuống"
							>
								<svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" stroke-width="2" stroke="currentColor" class="w-3.5 h-3.5">
									<path stroke-linecap="round" stroke-linejoin="round" d="M3 16.5v2.25A2.25 2.25 0 0 0 5.25 21h13.5A2.25 2.25 0 0 0 21.75 18.75V16.5M16.5 12 12 16.5m0 0L7.5 12m4.5 4.5V3" />
								</svg>
							</button>
						{/if}
						<button
							onclick={() => openShareModal(item)}
							class="p-1 text-zinc-400 hover:text-sky-300 rounded cursor-pointer"
							title="Chia sẻ bằng đường dẫn"
						>
							<svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" stroke-width="2" stroke="currentColor" class="w-3.5 h-3.5">
								<path stroke-linecap="round" stroke-linejoin="round" d="M7.217 10.907a2.25 2.25 0 1 0 0 2.186m0-2.186c.18.324.283.696.283 1.093s-.103.77-.283 1.093m0-2.186 9.566-5.314m-9.566 7.5 9.566 5.314m0 0a2.25 2.25 0 1 0 3.935 2.186 2.25 2.25 0 0 0-3.935-2.186Zm0-12.814a2.25 2.25 0 1 0 3.933-2.185 2.25 2.25 0 0 0-3.933 2.185Z" />
							</svg>
						</button>
						<button
							onclick={() => openRenameModal(item)}
							class="p-1 text-zinc-400 hover:text-amber-300 rounded cursor-pointer"
							title="Đổi tên"
						>
							<svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" stroke-width="2" stroke="currentColor" class="w-3.5 h-3.5">
								<path stroke-linecap="round" stroke-linejoin="round" d="m16.862 4.487 1.687-1.688a1.875 1.875 0 1 1 2.652 2.652L10.582 16.07a4.5 4.5 0 0 1-1.897 1.13L6 18l.8-2.685a4.5 4.5 0 0 1 1.13-1.897l8.932-8.931Zm0 0L19.5 7.125M18 14v4.75A2.25 2.25 0 0 1 15.75 21H5.25A2.25 2.25 0 0 1 3 18.75V8.25A2.25 2.25 0 0 1 5.25 6H10" />
							</svg>
						</button>
						<button
							onclick={() => (deleteTarget = item)}
							class="p-1 text-zinc-500 hover:text-rose-400 rounded cursor-pointer"
							title="Xóa"
						>
							<svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" stroke-width="2" stroke="currentColor" class="w-3.5 h-3.5">
								<path stroke-linecap="round" stroke-linejoin="round" d="m14.74 9-.346 9m-4.788 0L9.26 9m9.968-3.21c.342.052.682.107 1.022.166m-1.022-.165L18.16 19.673a2.25 2.25 0 0 1-2.244 2.077H8.084a2.25 2.25 0 0 1-2.244-2.077L4.772 5.79m14.456 0a48.108 48.108 0 0 0-3.478-.397m-12 .562c.34-.059.68-.114 1.022-.165m0 0a48.11 48.11 0 0 1 3.478-.397m7.5 0v-.916c0-1.18-.91-2.164-2.09-2.201a51.964 51.964 0 0 0-3.32 0c-1.18.037-2.09 1.022-2.09 2.201v.916m7.5 0a48.667 48.667 0 0 0-7.5 0" />
							</svg>
						</button>
					</div>
				</div>
			{/each}
		</div>
	{/if}
</div>

<!-- MODAL: TẠO THƯ MỤC MỚI -->
{#if showNewFolderModal}
	<div class="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/70 backdrop-blur-sm animate-fadeIn">
		<div class="bg-zinc-900 border border-zinc-800 rounded-2xl p-6 max-w-sm w-full space-y-4 shadow-2xl">
			<h3 class="text-base font-bold text-white flex items-center gap-2">
				<svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" stroke-width="2" stroke="currentColor" class="w-5 h-5 text-amber-400">
					<path stroke-linecap="round" stroke-linejoin="round" d="M12 10.5v6m3-3H9m4.06-7.19-2.12-2.12a1.5 1.5 0 0 0-1.061-.44H4.5A2.25 2.25 0 0 0 2.25 6v12a2.25 2.25 0 0 0 2.25 2.25h15A2.25 2.25 0 0 0 21.75 18V9a2.25 2.25 0 0 0-2.25-2.25h-5.379a1.5 1.5 0 0 1-1.06-.44Z" />
				</svg>
				Tạo thư mục mới
			</h3>
			<p class="text-xs text-zinc-400">Nhập tên thư mục muốn tạo bên trong <code class="bg-zinc-950 px-1 py-0.5 rounded text-indigo-400">/{currentPath}</code></p>
			<input
				type="text"
				placeholder="Ví dụ: backups, logs, temp..."
				bind:value={newFolderName}
				class="w-full bg-zinc-950 border border-zinc-800 text-zinc-100 placeholder-zinc-500 rounded-xl px-3.5 py-2 text-sm focus:outline-none focus:ring-2 focus:ring-indigo-500"
			/>
			<div class="flex items-center justify-end gap-2 pt-2">
				<button
					onclick={() => (showNewFolderModal = false)}
					class="px-4 py-2 rounded-xl text-xs font-semibold text-zinc-400 hover:text-white hover:bg-zinc-800 transition-all cursor-pointer"
				>
					Hủy
				</button>
				<button
					onclick={handleCreateFolder}
					disabled={isCreatingFolder || !newFolderName.trim()}
					class="px-4 py-2 rounded-xl text-xs font-bold bg-indigo-600 hover:bg-indigo-500 text-white transition-all cursor-pointer disabled:opacity-50"
				>
					{isCreatingFolder ? 'Đang tạo...' : 'Tạo mới'}
				</button>
			</div>
		</div>
	</div>
{/if}

<!-- MODAL: ĐỔI TÊN FILE / THƯ MỤC -->
{#if renameTarget}
	<div class="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/70 backdrop-blur-sm animate-fadeIn">
		<div class="bg-zinc-900 border border-zinc-800 rounded-2xl p-6 max-w-sm w-full space-y-4 shadow-2xl">
			<h3 class="text-base font-bold text-white flex items-center gap-2">
				<svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" stroke-width="2" stroke="currentColor" class="w-5 h-5 text-amber-400">
					<path stroke-linecap="round" stroke-linejoin="round" d="m16.862 4.487 1.687-1.688a1.875 1.875 0 1 1 2.652 2.652L10.582 16.07a4.5 4.5 0 0 1-1.897 1.13L6 18l.8-2.685a4.5 4.5 0 0 1 1.13-1.897l8.932-8.931Zm0 0L19.5 7.125M18 14v4.75A2.25 2.25 0 0 1 15.75 21H5.25A2.25 2.25 0 0 1 3 18.75V8.25A2.25 2.25 0 0 1 5.25 6H10" />
				</svg>
				Đổi tên {renameTarget.directory ? 'thư mục' : 'tệp tin'}
			</h3>
			<p class="text-xs text-zinc-400">Nhập tên mới cho <code class="bg-zinc-950 px-1 py-0.5 rounded text-amber-400">{renameTarget.name}</code></p>
			<form onsubmit={(e) => { e.preventDefault(); confirmRename(); }}>
				<input
					type="text"
					bind:value={renameNewName}
					class="w-full bg-zinc-950 border border-zinc-800 text-zinc-100 placeholder-zinc-500 rounded-xl px-3.5 py-2 text-sm focus:outline-none focus:ring-2 focus:ring-amber-500"
					autofocus
				/>
				<div class="flex items-center justify-end gap-2 pt-4">
					<button
						type="button"
						onclick={() => (renameTarget = null)}
						class="px-4 py-2 rounded-xl text-xs font-semibold text-zinc-400 hover:text-white hover:bg-zinc-800 transition-all cursor-pointer"
					>
						Hủy
					</button>
					<button
						type="submit"
						disabled={isRenaming || !renameNewName.trim() || renameNewName.trim() === renameTarget.name}
						class="px-4 py-2 rounded-xl text-xs font-bold bg-amber-600 hover:bg-amber-500 text-white transition-all cursor-pointer disabled:opacity-50"
					>
						{isRenaming ? 'Đang đổi tên...' : 'Đổi tên'}
					</button>
				</div>
			</form>
		</div>
	</div>
{/if}

<!-- MODAL: XÁC NHẬN XÓA -->
{#if deleteTarget}
	<div class="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/70 backdrop-blur-sm animate-fadeIn">
		<div class="bg-zinc-900 border border-rose-900/60 rounded-2xl p-6 max-w-sm w-full space-y-4 shadow-2xl">
			<div class="flex items-center gap-3">
				<div class="p-2.5 rounded-xl bg-rose-500/10 text-rose-400">
					<svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" stroke-width="2" stroke="currentColor" class="w-6 h-6">
						<path stroke-linecap="round" stroke-linejoin="round" d="m14.74 9-.346 9m-4.788 0L9.26 9m9.968-3.21c.342.052.682.107 1.022.166m-1.022-.165L18.16 19.673a2.25 2.25 0 0 1-2.244 2.077H8.084a2.25 2.25 0 0 1-2.244-2.077L4.772 5.79m14.456 0a48.108 48.108 0 0 0-3.478-.397m-12 .562c.34-.059.68-.114 1.022-.165m0 0a48.11 48.11 0 0 1 3.478-.397m7.5 0v-.916c0-1.18-.91-2.164-2.09-2.201a51.964 51.964 0 0 0-3.32 0c-1.18.037-2.09 1.022-2.09 2.201v.916m7.5 0a48.667 48.667 0 0 0-7.5 0" />
					</svg>
				</div>
				<div>
					<h3 class="text-sm font-bold text-white">Xác nhận xóa</h3>
					<p class="text-xs text-zinc-400 mt-0.5">Hành động này không thể hoàn tác.</p>
				</div>
			</div>
			<p class="text-xs text-zinc-300 bg-zinc-950 p-3 rounded-xl border border-zinc-800 break-all">
				Bạn có chắc chắn muốn xóa {deleteTarget.directory ? 'thư mục' : 'tệp tin'}: <b class="text-rose-400">{deleteTarget.name}</b>?
			</p>
			<div class="flex items-center justify-end gap-2 pt-2">
				<button
					onclick={() => (deleteTarget = null)}
					class="px-4 py-2 rounded-xl text-xs font-semibold text-zinc-400 hover:text-white hover:bg-zinc-800 transition-all cursor-pointer"
				>
					Hủy bỏ
				</button>
				<button
					onclick={confirmDelete}
					disabled={isDeleting}
					class="px-4 py-2 rounded-xl text-xs font-bold bg-rose-600 hover:bg-rose-500 text-white transition-all cursor-pointer disabled:opacity-50"
				>
					{isDeleting ? 'Đang xóa...' : 'Xóa vĩnh viễn'}
				</button>
			</div>
		</div>
	</div>
{/if}

<!-- MODAL: GỬI FILE TỪ THIẾT BỊ DI ĐỘNG (MOBILE TÁCH BIỆT HOÀN TOÀN) -->
<MobileFileUploadModal
	apiBase={apiBase}
	currentPath={currentPath}
	isOpen={showMobileUploadModal}
	onclose={() => (showMobileUploadModal = false)}
	onuploadSuccess={() => loadDirectory(currentPath)}
/>

<!-- MODAL: CHIA SẺ FILE / THƯ MỤC BẰNG ĐƯỜNG DẪN -->
{#if shareTarget}
	<div class="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/75 backdrop-blur-sm animate-fadeIn">
		<div class="bg-zinc-900 border border-zinc-800 rounded-2xl p-6 max-w-lg w-full space-y-4 shadow-2xl max-h-[90vh] overflow-y-auto">
			<div class="flex items-center justify-between border-b border-zinc-800 pb-3">
				<div class="flex items-center gap-2.5 min-w-0">
					<div class="p-2 rounded-xl bg-sky-500/10 text-sky-400 shrink-0">
						<svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" stroke-width="2" stroke="currentColor" class="w-5 h-5">
							<path stroke-linecap="round" stroke-linejoin="round" d="M7.217 10.907a2.25 2.25 0 1 0 0 2.186m0-2.186c.18.324.283.696.283 1.093s-.103.77-.283 1.093m0-2.186 9.566-5.314m-9.566 7.5 9.566 5.314m0 0a2.25 2.25 0 1 0 3.935 2.186 2.25 2.25 0 0 0-3.935-2.186Zm0-12.814a2.25 2.25 0 1 0 3.933-2.185 2.25 2.25 0 0 0-3.933 2.185Z" />
						</svg>
					</div>
					<div class="min-w-0">
						<h3 class="text-sm font-bold text-white">Chia sẻ {shareTarget.directory ? 'thư mục' : 'tệp tin'}</h3>
						<p class="text-[11px] text-zinc-400 truncate font-mono">{shareTarget.path}</p>
					</div>
				</div>
				<button onclick={() => (shareTarget = null)} class="text-zinc-400 hover:text-white text-xs px-2 py-1 rounded-lg hover:bg-zinc-800 cursor-pointer">Đóng</button>
			</div>

			{#if shareError}
				<div class="p-3 rounded-xl bg-rose-950/60 border border-rose-700 text-rose-200 text-xs">{shareError}</div>
			{/if}

			<div class="space-y-3 text-xs">
				<div>
					<label class="block text-zinc-400 mb-1 font-medium">Tiêu đề hiển thị (tùy chọn)</label>
					<input
						type="text"
						bind:value={shareTitle}
						placeholder="Nhập tiêu đề cho trang chia sẻ..."
						class="w-full bg-zinc-950 border border-zinc-800 rounded-xl px-3.5 py-2 text-zinc-100 outline-none focus:border-sky-500"
					/>
				</div>

				<div>
					<label class="block text-zinc-400 mb-1 font-medium">Thời hạn đường dẫn</label>
					<select
						bind:value={shareExpiresHours}
						class="w-full bg-zinc-950 border border-zinc-800 rounded-xl px-3.5 py-2 text-zinc-100 outline-none focus:border-sky-500 cursor-pointer"
					>
						<option value={0}>Không giới hạn thời gian</option>
						<option value={1}>1 giờ</option>
						<option value={24}>24 giờ (1 ngày)</option>
						<option value={168}>7 ngày</option>
						<option value={720}>30 ngày</option>
					</select>
				</div>

				{#if shareTarget.directory}
					<label class="flex items-center justify-between p-3 rounded-xl bg-zinc-950/80 border border-zinc-800 cursor-pointer">
						<div>
							<span class="block font-semibold text-zinc-200">Cho phép mọi người tải file lên thư mục này</span>
							<span class="block text-[11px] text-zinc-500">Người nhận link có thể xem, tải về và upload thêm tệp mới.</span>
						</div>
						<input type="checkbox" bind:checked={shareAllowUpload} class="w-4 h-4 accent-emerald-500 cursor-pointer" />
					</label>
				{/if}

				<button
					type="button"
					onclick={createShareLink}
					disabled={isCreatingShare}
					class="w-full py-2.5 rounded-xl text-xs font-bold bg-gradient-to-r from-sky-600 to-indigo-600 hover:from-sky-500 hover:to-indigo-500 text-white shadow-lg transition cursor-pointer disabled:opacity-50"
				>
					{isCreatingShare ? 'Đang tạo đường dẫn...' : 'Tạo đường dẫn chia sẻ'}
				</button>
			</div>

			{#if createdShareLink}
				<div class="p-4 rounded-xl bg-emerald-950/30 border border-emerald-500/30 space-y-3">
					<p class="text-xs font-bold text-emerald-300">Đường dẫn chia sẻ đã sẵn sàng:</p>
					<div class="flex items-center gap-2">
						<input
							type="text"
							readonly
							value={getShareUrl(createdShareLink.token)}
							class="flex-1 bg-zinc-950 border border-zinc-800 rounded-lg px-3 py-1.5 text-xs text-zinc-200 font-mono outline-none"
						/>
						<button
							type="button"
							onclick={() => createdShareLink && copyShareUrl(createdShareLink.token)}
							class="px-3 py-1.5 rounded-lg bg-emerald-600 hover:bg-emerald-500 text-white text-xs font-semibold cursor-pointer shrink-0"
						>
							{copySuccessToken === createdShareLink.token ? 'Đã chép!' : 'Sao chép'}
						</button>
						<a
							href={`/share/${createdShareLink.token}`}
							target="_blank"
							class="px-3 py-1.5 rounded-lg bg-zinc-800 hover:bg-zinc-700 text-zinc-200 text-xs font-semibold shrink-0"
						>
							Mở
						</a>
					</div>
					{#if shareQrDataUrl}
						<div class="flex justify-center pt-1">
							<img src={shareQrDataUrl} alt="QR Code Share" class="w-36 h-36 rounded-xl border border-zinc-800 p-1 bg-zinc-950" />
						</div>
					{/if}
				</div>
			{/if}

			{#if itemShareLinks.length > 0}
				<div class="pt-3 border-t border-zinc-800 space-y-2">
					<h4 class="text-xs font-semibold text-zinc-300">Các đường dẫn hiện có của mục này ({itemShareLinks.length})</h4>
					<div class="space-y-2 max-h-44 overflow-y-auto">
						{#each itemShareLinks as link (link.token)}
							<div class="p-2.5 rounded-xl bg-zinc-950 border border-zinc-800/80 flex items-center justify-between gap-2 text-[11px]">
								<div class="min-w-0">
									<div class="flex items-center gap-1.5">
										<span class="font-mono text-sky-400 font-semibold">/share/{link.token}</span>
										{#if link.allowUpload}
											<span class="px-1.5 py-0.5 rounded bg-emerald-500/15 text-emerald-300 text-[10px]">Cho upload</span>
										{/if}
									</div>
									<p class="text-zinc-500 mt-0.5">
										Tải xuống: {link.downloadCount} • Upload: {link.uploadCount} • Hạn: {link.expiresAt ? formatDate(link.expiresAt) : 'Vĩnh viễn'}
									</p>
								</div>
								<div class="flex items-center gap-1.5 shrink-0">
									<button
										type="button"
										onclick={() => openQrForLink(link)}
										class="px-2 py-1 rounded-lg bg-indigo-600/20 hover:bg-indigo-600/35 text-indigo-300 cursor-pointer"
										title="Hiện mã QR"
									>
										Mã QR
									</button>
									<button
										type="button"
										onclick={() => copyShareUrl(link.token)}
										class="px-2 py-1 rounded-lg bg-zinc-800 hover:bg-zinc-700 text-zinc-200 cursor-pointer"
									>
										{copySuccessToken === link.token ? 'Đã chép' : 'Chép'}
									</button>
									<button
										type="button"
										onclick={() => revokeShareLink(link.token)}
										class="px-2 py-1 rounded-lg bg-rose-500/15 hover:bg-rose-500/30 text-rose-300 cursor-pointer"
									>
										Thu hồi
									</button>
								</div>
							</div>
						{/each}
					</div>
				</div>
			{/if}
		</div>
	</div>
{/if}

<!-- MODAL: THƯ MỤC UPLOAD CÔNG KHAI (PUBLIC-UPLOADS) -->
{#if showPublicUploadModal}
	<div class="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/75 backdrop-blur-sm animate-fadeIn">
		<div class="bg-zinc-900 border border-emerald-500/30 rounded-2xl p-6 max-w-md w-full space-y-4 shadow-2xl">
			<div class="flex items-center justify-between border-b border-zinc-800 pb-3">
				<div class="flex items-center gap-2.5">
					<div class="p-2 rounded-xl bg-emerald-500/15 text-emerald-400">
						<svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" stroke-width="2" stroke="currentColor" class="w-5 h-5">
							<path stroke-linecap="round" stroke-linejoin="round" d="M12 16.5V9.75m0 0 3 3m-3-3-3 3M6.75 19.5a4.5 4.5 0 0 1-1.41-8.775 5.25 5.25 0 0 1 10.233-2.33 3 3 0 0 1 3.758 3.848A3.752 3.752 0 0 1 18 19.5H6.75Z" />
						</svg>
					</div>
					<div>
						<h3 class="text-sm font-bold text-white">Thư mục Upload Công Khai</h3>
						<p class="text-[11px] text-zinc-400">Thư mục lưu trữ: <code class="text-emerald-400">Public-Uploads</code></p>
					</div>
				</div>
				<button onclick={() => (showPublicUploadModal = false)} class="text-zinc-400 hover:text-white text-xs px-2 py-1 rounded-lg hover:bg-zinc-800 cursor-pointer">Đóng</button>
			</div>

			{#if isLoadingPublicUpload}
				<div class="py-10 text-center text-xs text-zinc-400">Đang khởi tạo thư mục công khai...</div>
			{:else if publicUploadLink}
				<p class="text-xs text-zinc-300 leading-relaxed">
					Gửi đường dẫn hoặc mã QR bên dưới cho bất kỳ ai để họ tải tệp tin lên server mà không cần tài khoản đăng nhập. Mọi tệp sẽ được lưu trong thư mục <strong class="text-emerald-300">Public-Uploads</strong>.
				</p>

				<div class="flex items-center gap-2">
					<input
						type="text"
						readonly
						value={getShareUrl(publicUploadLink.token)}
						class="flex-1 bg-zinc-950 border border-zinc-800 rounded-xl px-3 py-2 text-xs text-zinc-200 font-mono outline-none"
					/>
					<button
						type="button"
						onclick={() => publicUploadLink && copyShareUrl(publicUploadLink.token)}
						class="px-3.5 py-2 rounded-xl bg-emerald-600 hover:bg-emerald-500 text-white text-xs font-bold cursor-pointer shrink-0"
					>
						{copySuccessToken === publicUploadLink.token ? 'Đã chép!' : 'Sao chép'}
					</button>
				</div>

				{#if publicUploadQrUrl}
					<div class="flex justify-center py-2">
						<img src={publicUploadQrUrl} alt="QR Public Upload" class="w-44 h-44 rounded-2xl border border-zinc-800 p-2 bg-zinc-950" />
					</div>
				{/if}

				<div class="flex items-center justify-between gap-2 pt-2 border-t border-zinc-800 text-xs">
					<button
						type="button"
						onclick={() => {
							showPublicUploadModal = false;
							navigateTo(publicUploadLink?.targetPath || 'Public-Uploads');
						}}
						class="px-3.5 py-2 rounded-xl bg-zinc-800 hover:bg-zinc-700 text-zinc-200 font-semibold cursor-pointer"
					>
						Mở thư mục Public-Uploads
					</button>
					<a
						href={`/share/${publicUploadLink.token}`}
						target="_blank"
						class="px-3.5 py-2 rounded-xl bg-sky-600/20 hover:bg-sky-600/30 text-sky-300 border border-sky-500/30 font-semibold"
					>
						Mở trang Upload →
					</a>
				</div>
			{/if}
		</div>
	</div>
{/if}

<!-- MODAL: QUẢN LÝ TẤT CẢ LINK ĐÃ CHIA SẺ -->
{#if showAllLinksModal}
	<div class="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/75 backdrop-blur-sm animate-fadeIn">
		<div class="bg-zinc-900 border border-zinc-800 rounded-2xl p-6 max-w-2xl w-full space-y-4 shadow-2xl max-h-[85vh] flex flex-col">
			<div class="flex items-center justify-between border-b border-zinc-800 pb-3">
				<div>
					<h3 class="text-sm font-bold text-white">Danh sách đường dẫn đã chia sẻ ({allSharedLinks.length})</h3>
					<p class="text-[11px] text-zinc-400">Theo dõi lượt tải, lượt upload hoặc thu hồi quyền truy cập bất kỳ lúc nào.</p>
				</div>
				<button onclick={() => (showAllLinksModal = false)} class="text-zinc-400 hover:text-white text-xs px-2 py-1 rounded-lg hover:bg-zinc-800 cursor-pointer">Đóng</button>
			</div>

			<div class="flex-1 overflow-y-auto space-y-2.5">
				{#if isLoadingAllLinks}
					<div class="py-10 text-center text-xs text-zinc-500">Đang tải danh sách...</div>
				{:else if allSharedLinks.length === 0}
					<div class="py-12 text-center text-xs text-zinc-500">
						Chưa có đường dẫn chia sẻ nào. Hãy bấm nút chia sẻ trên tệp hoặc thư mục bất kỳ để tạo.
					</div>
				{:else}
					{#each allSharedLinks as link (link.token)}
						<div class="p-3.5 rounded-xl bg-zinc-950/80 border border-zinc-800 flex flex-col sm:flex-row sm:items-center justify-between gap-3 text-xs">
							<div class="min-w-0 space-y-1">
								<div class="flex flex-wrap items-center gap-2">
									<span class="font-bold text-zinc-100">{link.title || link.targetPath}</span>
									<span class="px-1.5 py-0.5 rounded text-[10px] font-semibold {link.directory ? 'bg-amber-500/15 text-amber-300' : 'bg-indigo-500/15 text-indigo-300'}">
										{link.directory ? 'Thư mục' : 'Tệp tin'}
									</span>
									{#if link.allowUpload}
										<span class="px-1.5 py-0.5 rounded text-[10px] font-semibold bg-emerald-500/15 text-emerald-300">Cho phép Upload</span>
									{/if}
								</div>
								<p class="text-[11px] text-zinc-400 font-mono truncate">
									Đường dẫn gốc: /{link.targetPath || '(Root)'}
								</p>
								<p class="text-[11px] text-zinc-500">
									URL: <span class="text-sky-400">/share/{link.token}</span> • Tải: {link.downloadCount} • Upload: {link.uploadCount} • Hạn: {link.expiresAt ? formatDate(link.expiresAt) : 'Vĩnh viễn'}
								</p>
							</div>

							<div class="flex items-center gap-2 shrink-0 self-end sm:self-center">
								<button
									type="button"
									onclick={() => openQrForLink(link)}
									class="px-3 py-1.5 rounded-lg bg-indigo-600/20 hover:bg-indigo-600/35 text-indigo-300 font-medium cursor-pointer"
									title="Hiện mã QR"
								>
									Mã QR
								</button>
								<button
									type="button"
									onclick={() => copyShareUrl(link.token)}
									class="px-3 py-1.5 rounded-lg bg-zinc-800 hover:bg-zinc-700 text-zinc-200 font-medium cursor-pointer"
								>
									{copySuccessToken === link.token ? 'Đã chép' : 'Sao chép'}
								</button>
								<a
									href={`/share/${link.token}`}
									target="_blank"
									class="px-3 py-1.5 rounded-lg bg-sky-600/20 hover:bg-sky-600/30 text-sky-300 font-medium"
								>
									Mở
								</a>
								<button
									type="button"
									onclick={() => revokeShareLink(link.token)}
									class="px-3 py-1.5 rounded-lg bg-rose-500/15 hover:bg-rose-500/30 text-rose-300 font-medium cursor-pointer"
								>
									Thu hồi
								</button>
							</div>
						</div>
					{/each}
				{/if}
			</div>
		</div>
	</div>
{/if}

<!-- MODAL: HIỂN THỊ MÃ QR CHO ĐƯỜNG DẪN ĐÃ CÓ -->
{#if qrPreviewLink}
	<div class="fixed inset-0 z-[60] flex items-center justify-center p-4 bg-black/80 backdrop-blur-sm animate-fadeIn">
		<div class="bg-zinc-900 border border-indigo-500/30 rounded-2xl p-6 max-w-sm w-full space-y-4 shadow-2xl text-center">
			<div class="flex items-center justify-between border-b border-zinc-800 pb-3 text-left">
				<div class="min-w-0">
					<h3 class="text-sm font-bold text-white truncate">{qrPreviewLink.title || qrPreviewLink.targetPath}</h3>
					<p class="text-[11px] text-sky-400 font-mono truncate">/share/{qrPreviewLink.token}</p>
				</div>
				<button
					type="button"
					onclick={() => {
						qrPreviewLink = null;
						qrPreviewDataUrl = '';
					}}
					class="text-zinc-400 hover:text-white text-xs px-2 py-1 rounded-lg hover:bg-zinc-800 cursor-pointer shrink-0"
				>
					Đóng
				</button>
			</div>

			{#if qrPreviewDataUrl}
				<div class="flex justify-center py-2">
					<img src={qrPreviewDataUrl} alt="QR Code" class="w-52 h-52 rounded-2xl border border-zinc-800 p-2 bg-zinc-950" />
				</div>
			{:else}
				<div class="py-12 text-xs text-zinc-500">Đang tạo mã QR...</div>
			{/if}

			<div class="flex items-center gap-2">
				<input
					type="text"
					readonly
					value={getShareUrl(qrPreviewLink.token)}
					class="flex-1 bg-zinc-950 border border-zinc-800 rounded-xl px-3 py-2 text-[11px] text-zinc-200 font-mono outline-none"
				/>
				<button
					type="button"
					onclick={() => qrPreviewLink && copyShareUrl(qrPreviewLink.token)}
					class="px-3 py-2 rounded-xl bg-emerald-600 hover:bg-emerald-500 text-white text-xs font-semibold cursor-pointer shrink-0"
				>
					{copySuccessToken === qrPreviewLink.token ? 'Đã chép!' : 'Chép'}
				</button>
			</div>

			<div class="flex items-center justify-between gap-2 pt-2 border-t border-zinc-800 text-xs">
				{#if qrPreviewDataUrl}
					<a
						href={qrPreviewDataUrl}
						download={`qr-${qrPreviewLink.token}.png`}
						class="flex-1 py-2 rounded-xl bg-zinc-800 hover:bg-zinc-700 text-zinc-200 font-semibold"
					>
						Tải ảnh QR
					</a>
				{/if}
				<a
					href={`/share/${qrPreviewLink.token}`}
					target="_blank"
					class="flex-1 py-2 rounded-xl bg-indigo-600 hover:bg-indigo-500 text-white font-semibold"
				>
					Mở đường dẫn
				</a>
			</div>
		</div>
	</div>
{/if}