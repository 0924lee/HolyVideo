using HolyVideo.Windows.Core.Models;

namespace HolyVideo.Windows.Core.Services;

public interface ILibraryService
{
    Task<IReadOnlyList<FavoriteRecord>> ListFavoritesAsync(CancellationToken cancellationToken = default);
    Task AddFavoriteAsync(FavoriteRecord favorite, CancellationToken cancellationToken = default);
    Task<bool> RemoveFavoriteAsync(string siteKey, string dramaId, CancellationToken cancellationToken = default);

    Task<IReadOnlyList<HistoryRecord>> ListHistoryAsync(CancellationToken cancellationToken = default);
    Task SaveHistoryAsync(HistoryRecord history, CancellationToken cancellationToken = default);
    Task<bool> RemoveHistoryAsync(string siteKey, string dramaId, CancellationToken cancellationToken = default);
}
