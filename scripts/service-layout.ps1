$script:ServiceLayoutPath=Join-Path (Split-Path $PSScriptRoot -Parent) 'config/services.json'
function Get-ServiceLayout {
    $layout=@(Get-Content -LiteralPath $script:ServiceLayoutPath -Raw -Encoding UTF8|ConvertFrom-Json)
    if($layout.Count -ne 9 -or @($layout.name|Select-Object -Unique).Count -ne 9){throw 'Invalid service registry'}
    for($index=0;$index -lt $layout.Count;$index++){
        if($layout[$index].name -notmatch '^[a-z]+$' -or $layout[$index].port -ne (8080+$index)){throw 'Service registry name/port mapping changed'}
    }
    return ,$layout
}
function Get-DatabaseServiceNames {
    return ,@((Get-ServiceLayout)|Where-Object database|ForEach-Object name)
}
