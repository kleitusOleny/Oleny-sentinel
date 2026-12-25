<script lang="ts">
	import { onMount } from 'svelte';

	interface ServerUser {
		username: string;
		uid: number;
		gid: number;
		primaryGroup: string;
		fullName: string;
		homeDir: string;
		shell: string;
		groups: string[];
		systemUser: boolean;
		sudoAccess: boolean;
		dockerAccess: boolean;
		rootlessDocker: boolean;
		containerCount: number;
		lingerEnabled: boolean;
		locked: boolean;
		roleBadge: 'root' | 'admin' | 'isolated' | 'standard' | 'system';
	}

	interface Props {
		apiBase?: string;
		onnavigateContainers?: (owner: string) => void;
	}

	let { apiBase = '/api', onnavigateContainers }: Props = $props();

	const COMMON_GROUPS = ['sudo', 'docker', 'users', 'playit', 'adm'];
	const ALLOWED_SHELLS = ['/bin/bash', '/bin/sh', '/usr/bin/zsh', '/usr/sbin/nologin', '/bin/false'];
	const DELETE_PROTECTED_USERS = new Set(['root', 'oleny']);

	let activeSubTab = $state<'linux' | 'sentinel'>('linux');
	let users = $state<ServerUser[]>([]);
	let allGroups = $state<string[]>([]);
	let execMode = $state('nsenter');
	let includeSystem = $state(false);
	let searchQuery = $state('');
	let isLoading = $state(true);
	let isBusy = $state(false);
	let errorMsg = $state('');
	let feedbackMsg = $state('');
	let feedbackType = $state<'success' | 'error'>('success');

	// Sentinel Access Emails
	let sentinelEmails = $state<string[]>([]);
	let newEmail = $state('');
	let isEmailLoading = $state(false);

	// Create User Modal
	let showCreateModal = $state(false);
	let createUsername = $state('');
	let createPassword = $state('');
	let createFullName = $state('');
	let createShell = $state('/bin/bash');
	let createGroups = $state<string[]>(['users']);
	let createCustomGroup = $state('');
	let createHome = $state(true);
	let createEnableLinger = $state(false);

	// Change Password Modal
	let passwordTarget = $state<ServerUser | null>(null);
	let newPassword = $state('');
	let confirmPassword = $state('');

	// Manage Groups Modal
	let groupsTarget = $state<ServerUser | null>(null);
	let editedGroups = $state<string[]>([]);
	let customGroupInput = $state('');

	// Delete User Modal
	let deleteTarget = $state<ServerUser | null>(null);
	let deleteRemoveHome = $state(false);

	function showFeedback(msg: string, type: 'success' | 'error' = 'success') {
		feedbackMsg = msg;
		feedbackType = type;
		setTimeout(() => {
			if (feedbackMsg === msg) feedbackMsg = '';
		}, 4500);
	}

	async function fetchUsers() {
		isLoading = true;
		errorMsg = '';
		try {
			const res = await fetch(`${apiBase}/users?includeSystem=${includeSystem}`);
			const data = await res.json();
			if (!res.ok || data.status === 'error') {
				throw new Error(data.message || 'Không thể tải danh sách user.');
			}
			users = data.users || [];
			allGroups = data.groups || [];
			execMode = data.execMode || 'nsenter';
		} catch (err: any) {
			errorMsg = err.message || 'Lỗi kết nối Backend.';
		} finally {
			isLoading = false;
		}
	}

	async function fetchSentinelEmails() {
		isEmailLoading = true;
		try {
			const res = await fetch(`${apiBase}/users/sentinel-access`);
			const data = await res.json();
			if (res.ok && data.status === 'success') {
				sentinelEmails = data.emails || [];
			}
		} catch (err: any) {
			showFeedback(`Lỗi tải danh sách email Sentinel: ${err.message}`, 'error');
		} finally {
			isEmailLoading = false;
		}
	}

	let humanUsers = $derived(users.filter((u) => !u.systemUser && u.uid !== 0));
	let adminCount = $derived(humanUsers.filter((u) => u.sudoAccess).length);
	let rootlessCount = $derived(humanUsers.filter((u) => u.rootlessDocker).length);
	let lockedCount = $derived(humanUsers.filter((u) => u.locked).length);

	let filteredUsers = $derived(
		users.filter((u) => {
			const q = searchQuery.trim().toLowerCase();
			if (!q) return true;
			return (
				u.username.toLowerCase().includes(q) ||
				(u.fullName || '').toLowerCase().includes(q) ||
				String(u.uid).includes(q) ||
				u.groups.some((g) => g.toLowerCase().includes(q)) ||
				u.roleBadge.toLowerCase().includes(q)
			);
		})
	);

	let isReadonly = $derived(execMode.toLowerCase() === 'readonly');

	function getSelectableGroups(extra: string[] = []): string[] {
		const set = new Set<string>([...COMMON_GROUPS, ...extra]);
		for (const g of allGroups) {
			if (COMMON_GROUPS.includes(g)) set.add(g);
		}
		return Array.from(set).sort((a, b) => {
			const ia = COMMON_GROUPS.indexOf(a);
			const ib = COMMON_GROUPS.indexOf(b);
			if (ia !== -1 && ib !== -1) return ia - ib;
			if (ia !== -1) return -1;
			if (ib !== -1) return 1;
			return a.localeCompare(b);
		});
	}

	function applyCreatePreset(preset: 'isolated' | 'admin') {
		if (preset === 'isolated') {
			createGroups = ['users'];
			createEnableLinger = true;
			createShell = '/bin/bash';
		} else {
			createGroups = ['sudo', 'docker', 'users'];
			createEnableLinger = false;
			createShell = '/bin/bash';
		}
	}

	function toggleGroupInList(list: string[], group: string): string[] {
		return list.includes(group) ? list.filter((g) => g !== group) : [...list, group];
	}

	function addCustomGroupToCreate() {
		const g = createCustomGroup.trim().toLowerCase();
		if (!g) return;
		if (!createGroups.includes(g)) {
			createGroups = [...createGroups, g];
		}
		createCustomGroup = '';
	}

	function addCustomGroupToEdit() {
		const g = customGroupInput.trim().toLowerCase();
		if (!g) return;
		if (!editedGroups.includes(g)) {
			editedGroups = [...editedGroups, g];
		}
		customGroupInput = '';
	}

	function openCreateModal() {
		createUsername = '';
		createPassword = '';
		createFullName = '';
		createShell = '/bin/bash';
		createGroups = ['users'];
		createCustomGroup = '';
		createHome = true;
		createEnableLinger = false;
		showCreateModal = true;
	}

	async function submitCreateUser() {
		if (!createUsername.trim()) {
			showFeedback('Vui lòng nhập username.', 'error');
			return;
		}
		isBusy = true;
		try {
			const res = await fetch(`${apiBase}/users`, {
				method: 'POST',
				headers: { 'Content-Type': 'application/json' },
				body: JSON.stringify({
					username: createUsername.trim(),
					password: createPassword,
					fullName: createFullName.trim(),
					shell: createShell,
					groups: createGroups,
					createHome,
					enableLinger: createEnableLinger
				})
			});
			const data = await res.json();
			if (data.status === 'error') {
				showFeedback(data.message || 'Tạo user thất bại.', 'error');
				return;
			}
			showCreateModal = false;
			showFeedback(data.message || 'Đã tạo user mới thành công.');
			await fetchUsers();
		} catch (err: any) {
			showFeedback(`Lỗi tạo user: ${err.message}`, 'error');
		} finally {
			isBusy = false;
		}
	}

	async function submitChangePassword() {
		if (!passwordTarget) return;
		if (newPassword.length < 4) {
			showFeedback('Mật khẩu phải có ít nhất 4 ký tự.', 'error');
			return;
		}
		if (newPassword !== confirmPassword) {
			showFeedback('Mật khẩu xác nhận không khớp.', 'error');
			return;
		}
		isBusy = true;
		try {
			const res = await fetch(`${apiBase}/users/${encodeURIComponent(passwordTarget.username)}/password`, {
				method: 'POST',
				headers: { 'Content-Type': 'application/json' },
				body: JSON.stringify({ password: newPassword })
			});
			const data = await res.json();
			if (data.status === 'error') {
				showFeedback(data.message || 'Đổi mật khẩu thất bại.', 'error');
				return;
			}
			passwordTarget = null;
			newPassword = '';
			confirmPassword = '';
			showFeedback(data.message || 'Đã đổi mật khẩu.');
		} catch (err: any) {
			showFeedback(`Lỗi đổi mật khẩu: ${err.message}`, 'error');
		} finally {
			isBusy = false;
		}
	}

	function openGroupsModal(u: ServerUser) {
		groupsTarget = u;
		editedGroups = [...u.groups];
		customGroupInput = '';
	}

	async function submitUpdateGroups() {
		if (!groupsTarget) return;
		isBusy = true;
		try {
			const res = await fetch(`${apiBase}/users/${encodeURIComponent(groupsTarget.username)}/groups`, {
				method: 'PUT',
				headers: { 'Content-Type': 'application/json' },
				body: JSON.stringify({ groups: editedGroups })
			});
			const data = await res.json();
			if (data.status === 'error') {
				showFeedback(data.message || 'Cập nhật nhóm thất bại.', 'error');
				return;
			}
			groupsTarget = null;
			showFeedback(data.message || 'Đã cập nhật nhóm.');
			await fetchUsers();
		} catch (err: any) {
			showFeedback(`Lỗi cập nhật nhóm: ${err.message}`, 'error');
		} finally {
			isBusy = false;
		}
	}

	async function toggleLockUser(u: ServerUser) {
		isBusy = true;
		try {
			const res = await fetch(`${apiBase}/users/${encodeURIComponent(u.username)}/lock`, {
				method: 'POST',
				headers: { 'Content-Type': 'application/json' },
				body: JSON.stringify({ locked: !u.locked })
			});
			const data = await res.json();
			if (data.status === 'error') {
				showFeedback(data.message || 'Thao tác khóa/mở khóa thất bại.', 'error');
				return;
			}
			showFeedback(data.message || 'Đã cập nhật trạng thái tài khoản.');
			await fetchUsers();
		} catch (err: any) {
			showFeedback(`Lỗi: ${err.message}`, 'error');
		} finally {
			isBusy = false;
		}
	}

	async function toggleLingerUser(u: ServerUser) {
		isBusy = true;
		try {
			const res = await fetch(`${apiBase}/users/${encodeURIComponent(u.username)}/linger`, {
				method: 'POST',
				headers: { 'Content-Type': 'application/json' },
				body: JSON.stringify({ enabled: !u.lingerEnabled })
			});
			const data = await res.json();
			if (data.status === 'error') {
				showFeedback(data.message || 'Cập nhật linger thất bại.', 'error');
				return;
			}
			showFeedback(data.message || 'Đã cập nhật systemd linger.');
			await fetchUsers();
		} catch (err: any) {
			showFeedback(`Lỗi: ${err.message}`, 'error');
		} finally {
			isBusy = false;
		}
	}

	async function submitDeleteUser() {
		if (!deleteTarget) return;
		isBusy = true;
		try {
			const res = await fetch(
				`${apiBase}/users/${encodeURIComponent(deleteTarget.username)}?removeHome=${deleteRemoveHome}`,
				{ method: 'DELETE' }
			);
			const data = await res.json();
			if (data.status === 'error') {
				showFeedback(data.message || 'Xóa user thất bại.', 'error');
				return;
			}
			deleteTarget = null;
			deleteRemoveHome = false;
			showFeedback(data.message || 'Đã xóa user.');
			await fetchUsers();
		} catch (err: any) {
			showFeedback(`Lỗi xóa user: ${err.message}`, 'error');
		} finally {
			isBusy = false;
		}
	}

	async function handleAddEmail() {
		const email = newEmail.trim();
		if (!email) return;
		isBusy = true;
		try {
			const res = await fetch(`${apiBase}/users/sentinel-access`, {
				method: 'POST',
				headers: { 'Content-Type': 'application/json' },
				body: JSON.stringify({ email })
			});
			const data = await res.json();
			if (data.status === 'error') {
				showFeedback(data.message || 'Không thể thêm email.', 'error');
				return;
			}
			sentinelEmails = data.emails || [];
			newEmail = '';
			showFeedback(`Đã cấp quyền Sentinel cho ${email}.`);
		} catch (err: any) {
			showFeedback(`Lỗi thêm email: ${err.message}`, 'error');
		} finally {
			isBusy = false;
		}
	}

	async function handleRemoveEmail(email: string) {
		if (!confirm(`Thu hồi quyền đăng nhập Sentinel của ${email}?`)) return;
		isBusy = true;
		try {
			const res = await fetch(`${apiBase}/users/sentinel-access?email=${encodeURIComponent(email)}`, {
				method: 'DELETE'
			});
			const data = await res.json();
			if (data.status === 'error') {
				showFeedback(data.message || 'Không thể xóa email.', 'error');
				return;
			}
			sentinelEmails = data.emails || [];
			showFeedback(`Đã thu hồi quyền của ${email}.`);
		} catch (err: any) {
			showFeedback(`Lỗi xóa email: ${err.message}`, 'error');
		} finally {
			isBusy = false;
		}
	}

	function roleLabel(role: ServerUser['roleBadge']): string {
		if (role === 'root') return 'ROOT';
		if (role === 'admin') return 'ADMIN';
		if (role === 'isolated') return 'ISOLATED';
		if (role === 'system') return 'SYSTEM';
		return 'USER';
	}

	function roleClass(role: ServerUser['roleBadge']): string {
		if (role === 'root') return 'bg-rose-500/15 text-rose-300 border-rose-500/30';
		if (role === 'admin') return 'bg-indigo-500/15 text-indigo-300 border-indigo-500/30';
		if (role === 'isolated') return 'bg-amber-500/15 text-amber-300 border-amber-500/30';
		if (role === 'system') return 'bg-zinc-800 text-zinc-400 border-zinc-700';
		return 'bg-sky-500/15 text-sky-300 border-sky-500/30';
	}

	onMount(() => {
		fetchUsers();
		fetchSentinelEmails();
	});
</script>

<div class="space-y-6">
	<!-- Sub-tab switcher -->
	<div class="flex flex-wrap items-center justify-between gap-3">
		<div class="inline-flex items-center p-1 bg-zinc-900/80 border border-zinc-800 rounded-2xl">
			<button
				onclick={() => (activeSubTab = 'linux')}
				class="px-4 py-2 rounded-xl text-xs font-bold transition-all cursor-pointer {activeSubTab === 'linux' ? 'bg-indigo-600 text-white shadow' : 'text-zinc-400 hover:text-zinc-200'}"
			>
				Linux Server Users ({humanUsers.length})
			</button>
			<button
				onclick={() => {
					activeSubTab = 'sentinel';
					fetchSentinelEmails();
				}}
				class="px-4 py-2 rounded-xl text-xs font-bold transition-all cursor-pointer {activeSubTab === 'sentinel' ? 'bg-indigo-600 text-white shadow' : 'text-zinc-400 hover:text-zinc-200'}"
			>
				Truy cập Sentinel ({sentinelEmails.length})
			</button>
		</div>

		<div class="flex items-center gap-2 text-[11px] font-mono">
			<span class="px-2.5 py-1 rounded-lg border {isReadonly ? 'bg-amber-500/10 text-amber-300 border-amber-500/30' : 'bg-emerald-500/10 text-emerald-300 border-emerald-500/30'}">
				Mode: {execMode}
			</span>
		</div>
	</div>

	<!-- Feedback Toast -->
	{#if feedbackMsg}
		<div class="px-4 py-3 rounded-xl text-xs font-semibold border {feedbackType === 'success' ? 'bg-emerald-500/10 text-emerald-300 border-emerald-500/30' : 'bg-rose-500/10 text-rose-300 border-rose-500/30'}">
			{feedbackMsg}
		</div>
	{/if}

	{#if errorMsg}
		<div class="px-4 py-3 rounded-xl text-xs font-semibold border bg-rose-950/40 text-rose-300 border-rose-800/80">
			{errorMsg}
		</div>
	{/if}

	{#if activeSubTab === 'linux'}
		<!-- KPI Summary Cards -->
		<div class="grid grid-cols-2 lg:grid-cols-4 gap-4">
			<div class="bg-zinc-900/40 border border-zinc-800/80 rounded-2xl p-4">
				<div class="text-xs text-zinc-400 font-medium">Human Users</div>
				<div class="text-2xl font-black font-mono text-zinc-100 mt-1">{humanUsers.length}</div>
			</div>
			<div class="bg-zinc-900/40 border border-zinc-800/80 rounded-2xl p-4">
				<div class="text-xs text-zinc-400 font-medium">Admin (sudo)</div>
				<div class="text-2xl font-black font-mono text-indigo-400 mt-1">{adminCount}</div>
			</div>
			<div class="bg-zinc-900/40 border border-zinc-800/80 rounded-2xl p-4">
				<div class="text-xs text-zinc-400 font-medium">Rootless Docker</div>
				<div class="text-2xl font-black font-mono text-amber-400 mt-1">{rootlessCount}</div>
			</div>
			<div class="bg-zinc-900/40 border border-zinc-800/80 rounded-2xl p-4">
				<div class="text-xs text-zinc-400 font-medium">Đang bị khóa</div>
				<div class="text-2xl font-black font-mono {lockedCount > 0 ? 'text-rose-400' : 'text-zinc-500'} mt-1">{lockedCount}</div>
			</div>
		</div>

		<!-- Filter & Action Bar -->
		<div class="flex flex-col md:flex-row justify-between items-stretch md:items-center gap-3 bg-zinc-900/30 p-4 border border-zinc-800/80 rounded-2xl">
			<div class="flex flex-wrap items-center gap-3 flex-1">
				<div class="relative w-full md:w-72">
					<input
						type="text"
						placeholder="Tìm username, tên, UID, nhóm..."
						bind:value={searchQuery}
						class="w-full bg-zinc-900/90 border border-zinc-800 text-zinc-100 placeholder-zinc-500 rounded-xl pl-9 pr-3 py-2 text-xs focus:outline-none focus:ring-2 focus:ring-indigo-500"
					/>
					<svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" stroke-width="2.5" stroke="currentColor" class="w-4 h-4 text-zinc-500 absolute left-3 top-2.5">
						<path stroke-linecap="round" stroke-linejoin="round" d="m21 21-5.197-5.197m0 0A7.5 7.5 0 1 0 5.196 5.196a7.5 7.5 0 0 0 10.637 10.636Z" />
					</svg>
				</div>

				<label class="inline-flex items-center gap-2 text-xs text-zinc-300 cursor-pointer select-none">
					<input
						type="checkbox"
						bind:checked={includeSystem}
						onchange={fetchUsers}
						class="rounded bg-zinc-900 border-zinc-700 text-indigo-600 focus:ring-indigo-500"
					/>
					<span>Hiện System Users</span>
				</label>
			</div>

			<div class="flex items-center gap-2">
				<button
					onclick={fetchUsers}
					disabled={isLoading}
					class="px-3 py-2 rounded-xl bg-zinc-800 hover:bg-zinc-700 text-zinc-200 text-xs font-semibold border border-zinc-700 transition-all cursor-pointer disabled:opacity-50"
				>
					Làm mới
				</button>
				<button
					onclick={openCreateModal}
					disabled={isReadonly || isBusy}
					class="px-4 py-2 rounded-xl bg-indigo-600 hover:bg-indigo-500 text-white text-xs font-bold shadow-lg shadow-indigo-950/40 transition-all cursor-pointer disabled:opacity-40"
				>
					+ Tạo User mới
				</button>
			</div>
		</div>

		<!-- Users Grid -->
		{#if isLoading && users.length === 0}
			<div class="grid grid-cols-1 lg:grid-cols-2 gap-4">
				{#each Array(4) as _}
					<div class="bg-zinc-900/20 border border-zinc-800 rounded-2xl p-5 space-y-3 animate-pulse">
						<div class="h-5 bg-zinc-800 rounded w-1/3"></div>
						<div class="h-3 bg-zinc-800 rounded w-2/3"></div>
						<div class="h-8 bg-zinc-800 rounded w-full"></div>
					</div>
				{/each}
			</div>
		{:else if filteredUsers.length === 0}
			<div class="text-center py-12 bg-zinc-900/10 border border-dashed border-zinc-800 rounded-2xl text-zinc-500 text-xs">
				Không tìm thấy user nào khớp bộ lọc.
			</div>
		{:else}
			<div class="grid grid-cols-1 lg:grid-cols-2 gap-4">
				{#each filteredUsers as u (u.username)}
					{@const isProtected = u.uid === 0 || u.systemUser}
					{@const isDeleteProtected = isProtected || DELETE_PROTECTED_USERS.has(u.username)}
					<div class="bg-zinc-900/40 backdrop-blur-md border border-zinc-800/80 rounded-2xl p-5 flex flex-col justify-between gap-4 hover:border-zinc-700 transition-all">
						<div class="space-y-3">
							<!-- Header -->
							<div class="flex items-start justify-between gap-2">
								<div class="min-w-0">
									<div class="flex items-center gap-2 flex-wrap">
										<h3 class="text-base font-extrabold text-zinc-100 font-mono truncate">{u.username}</h3>
										<span class="px-2 py-0.5 rounded-md text-[10px] font-bold font-mono border {roleClass(u.roleBadge)}">
											{roleLabel(u.roleBadge)}
										</span>
										{#if u.locked}
											<span class="px-2 py-0.5 rounded-md text-[10px] font-bold border bg-rose-500/15 text-rose-300 border-rose-500/30">
												LOCKED
											</span>
										{/if}
									</div>
									{#if u.fullName}
										<p class="text-xs text-zinc-400 mt-0.5">{u.fullName}</p>
									{/if}
								</div>
								<span class="text-[11px] font-mono text-zinc-400 bg-zinc-950/70 border border-zinc-800 px-2 py-1 rounded-lg shrink-0">
									{u.uid}:{u.gid}
								</span>
							</div>

							<!-- Metadata -->
							<div class="text-xs text-zinc-500 space-y-1 font-mono">
								<p class="truncate"><span class="font-sans text-zinc-600">Home:</span> {u.homeDir}</p>
								<p class="truncate"><span class="font-sans text-zinc-600">Shell:</span> {u.shell}</p>
							</div>

							<!-- Capability Badges -->
							<div class="flex flex-wrap gap-1.5">
								{#if u.sudoAccess}
									<span class="px-2 py-0.5 rounded-md text-[10px] font-semibold bg-indigo-500/10 text-indigo-300 border border-indigo-500/20">
										sudo
									</span>
								{/if}
								{#if u.dockerAccess}
									<span class="px-2 py-0.5 rounded-md text-[10px] font-semibold bg-sky-500/10 text-sky-300 border border-sky-500/20">
										docker (system)
									</span>
								{/if}
								{#if u.rootlessDocker}
									<button
										onclick={() => onnavigateContainers?.(u.username)}
										class="px-2 py-0.5 rounded-md text-[10px] font-semibold bg-amber-500/10 text-amber-300 border border-amber-500/30 hover:bg-amber-500/20 transition cursor-pointer"
										title="Xem container rootless của {u.username}"
									>
										Rootless Docker ({u.containerCount})
									</button>
								{:else if u.uid === 0}
									<button
										onclick={() => onnavigateContainers?.('system')}
										class="px-2 py-0.5 rounded-md text-[10px] font-semibold bg-sky-500/10 text-sky-300 border border-sky-500/30 hover:bg-sky-500/20 transition cursor-pointer"
									>
										System Containers ({u.containerCount})
									</button>
								{/if}
								{#if u.lingerEnabled}
									<span class="px-2 py-0.5 rounded-md text-[10px] font-semibold bg-emerald-500/10 text-emerald-300 border border-emerald-500/20">
										Linger ON
									</span>
								{/if}
							</div>

							<!-- Groups -->
							<div class="flex flex-wrap items-center gap-1 pt-1">
								<span class="text-[10px] text-zinc-500 mr-1">Groups:</span>
								{#each u.groups as g}
									<span class="px-1.5 py-0.5 rounded bg-zinc-950/70 border border-zinc-800 text-[10px] font-mono text-zinc-300">
										{g}
									</span>
								{/each}
							</div>
						</div>

						<!-- Actions -->
						{#if !u.systemUser}
							<div class="flex flex-wrap gap-2 pt-3 border-t border-zinc-800/60">
								<button
									onclick={() => {
										passwordTarget = u;
										newPassword = '';
										confirmPassword = '';
									}}
									disabled={isReadonly || isBusy}
									class="px-2.5 py-1.5 rounded-lg text-[11px] font-semibold bg-zinc-900 hover:bg-zinc-800 text-zinc-300 border border-zinc-800 transition cursor-pointer disabled:opacity-40"
								>
									Đổi mật khẩu
								</button>

								{#if !isProtected}
									<button
										onclick={() => openGroupsModal(u)}
										disabled={isReadonly || isBusy}
										class="px-2.5 py-1.5 rounded-lg text-[11px] font-semibold bg-zinc-900 hover:bg-zinc-800 text-zinc-300 border border-zinc-800 transition cursor-pointer disabled:opacity-40"
									>
										Nhóm
									</button>

									<button
										onclick={() => toggleLingerUser(u)}
										disabled={isReadonly || isBusy}
										class="px-2.5 py-1.5 rounded-lg text-[11px] font-semibold border transition cursor-pointer disabled:opacity-40 {u.lingerEnabled ? 'bg-emerald-500/10 text-emerald-300 border-emerald-500/30 hover:bg-emerald-500/20' : 'bg-zinc-900 text-zinc-300 border-zinc-800 hover:bg-zinc-800'}"
									>
										{u.lingerEnabled ? 'Tắt Linger' : 'Bật Linger'}
									</button>

									<button
										onclick={() => toggleLockUser(u)}
										disabled={isReadonly || isBusy}
										class="px-2.5 py-1.5 rounded-lg text-[11px] font-semibold border transition cursor-pointer disabled:opacity-40 {u.locked ? 'bg-emerald-500/10 text-emerald-300 border-emerald-500/30 hover:bg-emerald-500/20' : 'bg-amber-500/10 text-amber-300 border-amber-500/30 hover:bg-amber-500/20'}"
									>
										{u.locked ? 'Mở khóa' : 'Khóa'}
									</button>
								{/if}

								{#if !isDeleteProtected}
									<button
										onclick={() => {
											deleteTarget = u;
											deleteRemoveHome = false;
										}}
										disabled={isReadonly || isBusy}
										class="px-2.5 py-1.5 rounded-lg text-[11px] font-semibold bg-rose-500/10 text-rose-300 border border-rose-500/30 hover:bg-rose-600 hover:text-white transition cursor-pointer disabled:opacity-40 ml-auto"
									>
										Xóa
									</button>
								{/if}
							</div>
						{/if}
					</div>
				{/each}
			</div>
		{/if}
	{:else}
		<!-- Sentinel Access Emails Panel -->
		<div class="bg-zinc-900/40 border border-zinc-800/80 rounded-2xl p-6 space-y-5 max-w-2xl">
			<div>
				<h3 class="text-base font-extrabold text-zinc-100">Danh sách Email truy cập Sentinel</h3>
				<p class="text-xs text-zinc-400 mt-1">Chỉ những tài khoản Google trong danh sách này mới có thể đăng nhập vào bảng điều khiển Sentinel (<code class="font-mono text-zinc-300">allow_accesss.txt</code>).</p>
			</div>

			<form
				onsubmit={(e) => {
					e.preventDefault();
					handleAddEmail();
				}}
				class="flex gap-2"
			>
				<input
					type="email"
					bind:value={newEmail}
					placeholder="user@example.com"
					required
					class="flex-1 bg-zinc-950 border border-zinc-800 rounded-xl px-3.5 py-2 text-xs text-zinc-100 placeholder-zinc-500 focus:outline-none focus:ring-2 focus:ring-indigo-500"
				/>
				<button
					type="submit"
					disabled={isBusy || !newEmail.trim()}
					class="px-4 py-2 rounded-xl bg-indigo-600 hover:bg-indigo-500 text-white text-xs font-bold transition cursor-pointer disabled:opacity-40"
				>
					+ Thêm Email
				</button>
			</form>

			{#if isEmailLoading}
				<p class="text-xs text-zinc-500">Đang tải danh sách...</p>
			{:else if sentinelEmails.length === 0}
				<p class="text-xs text-zinc-500 italic">Chưa có email nào.</p>
			{:else}
				<div class="divide-y divide-zinc-800/80 border border-zinc-800/80 rounded-xl overflow-hidden">
					{#each sentinelEmails as email}
						<div class="flex items-center justify-between px-4 py-3 bg-zinc-950/40">
							<span class="font-mono text-xs text-zinc-200">{email}</span>
							<button
								onclick={() => handleRemoveEmail(email)}
								disabled={isBusy || sentinelEmails.length <= 1}
								class="px-2.5 py-1 rounded-lg text-[11px] font-semibold bg-rose-500/10 text-rose-300 border border-rose-500/20 hover:bg-rose-600 hover:text-white transition cursor-pointer disabled:opacity-30"
								title={sentinelEmails.length <= 1 ? 'Không thể xóa email cuối cùng' : 'Xóa email'}
							>
								Xóa
							</button>
						</div>
					{/each}
				</div>
			{/if}
		</div>
	{/if}
</div>

<!-- MODAL: CREATE USER -->
{#if showCreateModal}
	<div class="fixed inset-0 z-50 bg-black/75 backdrop-blur-sm flex items-center justify-center p-4">
		<div class="bg-zinc-900 border border-zinc-800 rounded-2xl w-full max-w-lg p-6 space-y-4 shadow-2xl max-h-[90vh] overflow-y-auto">
			<div class="flex items-center justify-between">
				<h3 class="text-base font-extrabold text-white">Tạo Linux User mới</h3>
				<button onclick={() => (showCreateModal = false)} class="text-zinc-400 hover:text-white cursor-pointer">✕</button>
			</div>

			<!-- Quick Presets -->
			<div class="flex items-center gap-2 text-xs">
				<span class="text-zinc-500">Mẫu nhanh:</span>
				<button
					type="button"
					onclick={() => applyCreatePreset('isolated')}
					class="px-2.5 py-1 rounded-lg bg-amber-500/15 text-amber-300 border border-amber-500/30 hover:bg-amber-500/25 font-semibold cursor-pointer"
				>
					User cô lập (users + linger)
				</button>
				<button
					type="button"
					onclick={() => applyCreatePreset('admin')}
					class="px-2.5 py-1 rounded-lg bg-indigo-500/15 text-indigo-300 border border-indigo-500/30 hover:bg-indigo-500/25 font-semibold cursor-pointer"
				>
					Admin (sudo + docker)
				</button>
			</div>

			<div class="space-y-3 text-xs">
				<div class="grid grid-cols-1 sm:grid-cols-2 gap-3">
					<div>
						<label for="create-username" class="block text-zinc-400 mb-1 font-semibold">Username *</label>
						<input
							id="create-username"
							type="text"
							bind:value={createUsername}
							placeholder="vd: devuser"
							class="w-full bg-zinc-950 border border-zinc-800 rounded-xl px-3 py-2 text-zinc-100 font-mono focus:outline-none focus:ring-1 focus:ring-indigo-500"
						/>
					</div>
					<div>
						<label for="create-fullname" class="block text-zinc-400 mb-1 font-semibold">Tên hiển thị</label>
						<input
							id="create-fullname"
							type="text"
							bind:value={createFullName}
							placeholder="vd: Nguyen Van A"
							class="w-full bg-zinc-950 border border-zinc-800 rounded-xl px-3 py-2 text-zinc-100 focus:outline-none focus:ring-1 focus:ring-indigo-500"
						/>
					</div>
				</div>

				<div class="grid grid-cols-1 sm:grid-cols-2 gap-3">
					<div>
						<label for="create-password" class="block text-zinc-400 mb-1 font-semibold">Mật khẩu (tùy chọn)</label>
						<input
							id="create-password"
							type="password"
							bind:value={createPassword}
							placeholder="Ít nhất 4 ký tự"
							class="w-full bg-zinc-950 border border-zinc-800 rounded-xl px-3 py-2 text-zinc-100 focus:outline-none focus:ring-1 focus:ring-indigo-500"
						/>
					</div>
					<div>
						<label for="create-shell" class="block text-zinc-400 mb-1 font-semibold">Shell</label>
						<select
							id="create-shell"
							bind:value={createShell}
							class="w-full bg-zinc-950 border border-zinc-800 rounded-xl px-3 py-2 text-zinc-100 font-mono focus:outline-none focus:ring-1 focus:ring-indigo-500"
						>
							{#each ALLOWED_SHELLS as sh}
								<option value={sh}>{sh}</option>
							{/each}
						</select>
					</div>
				</div>

				<div>
					<div class="text-zinc-400 mb-1.5 font-semibold">Nhóm (Groups)</div>
					<div class="flex flex-wrap gap-1.5 mb-2">
						{#each getSelectableGroups(createGroups) as g}
							<button
								type="button"
								onclick={() => (createGroups = toggleGroupInList(createGroups, g))}
								class="px-2.5 py-1 rounded-lg font-mono border transition cursor-pointer {createGroups.includes(g) ? 'bg-indigo-600/30 text-indigo-200 border-indigo-500/60' : 'bg-zinc-950 text-zinc-400 border-zinc-800 hover:text-zinc-200'}"
							>
								{g}
							</button>
						{/each}
					</div>
					<div class="flex gap-2">
						<input
							type="text"
							bind:value={createCustomGroup}
							placeholder="Thêm nhóm khác..."
							class="flex-1 bg-zinc-950 border border-zinc-800 rounded-xl px-3 py-1.5 text-zinc-100 font-mono focus:outline-none"
						/>
						<button type="button" onclick={addCustomGroupToCreate} class="px-3 py-1.5 rounded-xl bg-zinc-800 text-zinc-200 font-semibold cursor-pointer">
							Thêm
						</button>
					</div>
				</div>

				<div class="flex flex-wrap gap-4 pt-1">
					<label class="inline-flex items-center gap-2 text-zinc-300 cursor-pointer">
						<input type="checkbox" bind:checked={createHome} class="rounded bg-zinc-950 border-zinc-700" />
						<span>Tạo thư mục home (<code class="font-mono">-m</code>)</span>
					</label>
					<label class="inline-flex items-center gap-2 text-zinc-300 cursor-pointer">
						<input type="checkbox" bind:checked={createEnableLinger} class="rounded bg-zinc-950 border-zinc-700" />
						<span>Bật systemd linger (hỗ trợ Rootless Docker)</span>
					</label>
				</div>
			</div>

			<div class="flex justify-end gap-2 pt-2 border-t border-zinc-800">
				<button onclick={() => (showCreateModal = false)} class="px-3.5 py-2 rounded-xl bg-zinc-800 text-zinc-300 text-xs font-semibold cursor-pointer">Hủy</button>
				<button onclick={submitCreateUser} disabled={isBusy} class="px-4 py-2 rounded-xl bg-indigo-600 hover:bg-indigo-500 text-white text-xs font-bold cursor-pointer disabled:opacity-40">
					{isBusy ? 'Đang tạo...' : 'Tạo User'}
				</button>
			</div>
		</div>
	</div>
{/if}

<!-- MODAL: CHANGE PASSWORD -->
{#if passwordTarget}
	<div class="fixed inset-0 z-50 bg-black/75 backdrop-blur-sm flex items-center justify-center p-4">
		<div class="bg-zinc-900 border border-zinc-800 rounded-2xl w-full max-w-md p-6 space-y-4 shadow-2xl">
			<div class="flex items-center justify-between">
				<h3 class="text-base font-extrabold text-white">Đổi mật khẩu: <span class="font-mono text-indigo-400">{passwordTarget.username}</span></h3>
				<button onclick={() => (passwordTarget = null)} class="text-zinc-400 hover:text-white cursor-pointer">✕</button>
			</div>
			<div class="space-y-3 text-xs">
				<div>
					<label for="new-pw" class="block text-zinc-400 mb-1 font-semibold">Mật khẩu mới</label>
					<input id="new-pw" type="password" bind:value={newPassword} class="w-full bg-zinc-950 border border-zinc-800 rounded-xl px-3 py-2 text-zinc-100 focus:outline-none focus:ring-1 focus:ring-indigo-500" />
				</div>
				<div>
					<label for="confirm-pw" class="block text-zinc-400 mb-1 font-semibold">Xác nhận mật khẩu</label>
					<input id="confirm-pw" type="password" bind:value={confirmPassword} class="w-full bg-zinc-950 border border-zinc-800 rounded-xl px-3 py-2 text-zinc-100 focus:outline-none focus:ring-1 focus:ring-indigo-500" />
				</div>
			</div>
			<div class="flex justify-end gap-2 pt-2 border-t border-zinc-800">
				<button onclick={() => (passwordTarget = null)} class="px-3.5 py-2 rounded-xl bg-zinc-800 text-zinc-300 text-xs font-semibold cursor-pointer">Hủy</button>
				<button onclick={submitChangePassword} disabled={isBusy} class="px-4 py-2 rounded-xl bg-indigo-600 hover:bg-indigo-500 text-white text-xs font-bold cursor-pointer disabled:opacity-40">
					Lưu mật khẩu
				</button>
			</div>
		</div>
	</div>
{/if}

<!-- MODAL: MANAGE GROUPS -->
{#if groupsTarget}
	{@const addingPrivileged = (editedGroups.includes('docker') && !groupsTarget.dockerAccess) || (editedGroups.includes('sudo') && !groupsTarget.sudoAccess)}
	<div class="fixed inset-0 z-50 bg-black/75 backdrop-blur-sm flex items-center justify-center p-4">
		<div class="bg-zinc-900 border border-zinc-800 rounded-2xl w-full max-w-md p-6 space-y-4 shadow-2xl">
			<div class="flex items-center justify-between">
				<h3 class="text-base font-extrabold text-white">Quản lý nhóm: <span class="font-mono text-indigo-400">{groupsTarget.username}</span></h3>
				<button onclick={() => (groupsTarget = null)} class="text-zinc-400 hover:text-white cursor-pointer">✕</button>
			</div>

			{#if addingPrivileged}
				<div class="p-3 rounded-xl bg-amber-500/10 border border-amber-500/30 text-amber-300 text-[11px]">
					Cảnh báo: Thêm nhóm <code class="font-mono font-bold">docker</code> hoặc <code class="font-mono font-bold">sudo</code> sẽ cấp quyền tương đương root trên host và phá vỡ tính cô lập!
				</div>
			{/if}

			<div class="space-y-3 text-xs">
				<div class="flex flex-wrap gap-1.5">
					{#each getSelectableGroups(editedGroups) as g}
						<button
							type="button"
							onclick={() => (editedGroups = toggleGroupInList(editedGroups, g))}
							class="px-2.5 py-1 rounded-lg font-mono border transition cursor-pointer {editedGroups.includes(g) ? 'bg-indigo-600/30 text-indigo-200 border-indigo-500/60' : 'bg-zinc-950 text-zinc-400 border-zinc-800 hover:text-zinc-200'}"
						>
							{g}
						</button>
					{/each}
				</div>

				<div class="flex gap-2">
					<input
						type="text"
						bind:value={customGroupInput}
						placeholder="Thêm nhóm khác..."
						class="flex-1 bg-zinc-950 border border-zinc-800 rounded-xl px-3 py-1.5 text-zinc-100 font-mono focus:outline-none"
					/>
					<button type="button" onclick={addCustomGroupToEdit} class="px-3 py-1.5 rounded-xl bg-zinc-800 text-zinc-200 font-semibold cursor-pointer">
						Thêm
					</button>
				</div>
			</div>

			<div class="flex justify-end gap-2 pt-2 border-t border-zinc-800">
				<button onclick={() => (groupsTarget = null)} class="px-3.5 py-2 rounded-xl bg-zinc-800 text-zinc-300 text-xs font-semibold cursor-pointer">Hủy</button>
				<button onclick={submitUpdateGroups} disabled={isBusy} class="px-4 py-2 rounded-xl bg-indigo-600 hover:bg-indigo-500 text-white text-xs font-bold cursor-pointer disabled:opacity-40">
					Lưu thay đổi
				</button>
			</div>
		</div>
	</div>
{/if}

<!-- MODAL: DELETE USER CONFIRM -->
{#if deleteTarget}
	<div class="fixed inset-0 z-50 bg-black/75 backdrop-blur-sm flex items-center justify-center p-4">
		<div class="bg-zinc-900 border border-zinc-800 rounded-2xl w-full max-w-md p-6 space-y-4 shadow-2xl">
			<h3 class="text-base font-extrabold text-rose-400">Xóa user <span class="font-mono">{deleteTarget.username}</span>?</h3>
			<p class="text-xs text-zinc-400">Thao tác này sẽ xóa tài khoản Linux trên máy chủ <code class="font-mono text-zinc-300">oleny-server</code>.</p>
			<label class="inline-flex items-center gap-2 text-xs text-zinc-300 cursor-pointer">
				<input type="checkbox" bind:checked={deleteRemoveHome} class="rounded bg-zinc-950 border-zinc-700" />
				<span>Xóa luôn thư mục home (<code class="font-mono">{deleteTarget.homeDir}</code>)</span>
			</label>
			<div class="flex justify-end gap-2 pt-2 border-t border-zinc-800">
				<button onclick={() => (deleteTarget = null)} class="px-3.5 py-2 rounded-xl bg-zinc-800 text-zinc-300 text-xs font-semibold cursor-pointer">Hủy</button>
				<button onclick={submitDeleteUser} disabled={isBusy} class="px-4 py-2 rounded-xl bg-rose-600 hover:bg-rose-500 text-white text-xs font-bold cursor-pointer disabled:opacity-40">
					Xác nhận xóa
				</button>
			</div>
		</div>
	</div>
{/if}
